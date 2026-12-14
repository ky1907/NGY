package com.example.ngy_kintai.Controller;

import com.example.ngy_kintai.Entity.user_Entity;
import com.example.ngy_kintai.Repository.user_Repository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpSession;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
public class user_editController {

    @Autowired
    private user_Repository userRepository;

    @PersistenceContext
    private EntityManager entityManager;

    // 管理者権限チェック（ログイン中の user_Entity の roleId を直接参照）
    private boolean isAdmin(user_Entity loginUser) {
        return loginUser != null && "R01".equals(loginUser.getRoleId());
    }

    // マスタテーブルから表示順を保ったリスト（各要素は [id, name] の Object[]）を取得
    @SuppressWarnings("unchecked")
    private List<Object[]> fetchMasterRows(String sql) {
        return entityManager.createNativeQuery(sql).getResultList();
    }

    // Object[] のリスト（[0]=id, [1]=name）から id -> name の Map を作成
    private Map<String, String> toNameMap(List<Object[]> rows) {
        Map<String, String> map = new HashMap<>();
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                map.put(row[0].toString(), row[1].toString());
            }
        }
        return map;
    }

    // ユーザ管理・登録画面（S0108）表示
    @GetMapping("/user_edit")
    public String showUserEdit(HttpSession session, Model model) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        model.addAttribute("loginUser", loginUser);

        List<user_Entity> userList = userRepository.findAll();
        model.addAttribute("userList", userList);
        if (!model.containsAttribute("userForm")) {
            model.addAttribute("userForm", new user_Entity());
        }

        List<Object[]> deptRows = fetchMasterRows(
                "SELECT department_id, department_name FROM department ORDER BY department_id");
        List<Object[]> locRows = fetchMasterRows(
                "SELECT work_location_id, work_location_name FROM work_location ORDER BY work_location_id");
        List<Object[]> roleRows = fetchMasterRows(
                "SELECT role_id, role_name FROM role ORDER BY role_id");

        model.addAttribute("deptList", deptRows);
        model.addAttribute("locList", locRows);
        model.addAttribute("roleList", roleRows);
        model.addAttribute("deptMap", toNameMap(deptRows));
        model.addAttribute("locMap", toNameMap(locRows));
        model.addAttribute("roleMap", toNameMap(roleRows));

        return "user_edit";
    }

    // ユーザ新規登録処理（ID・名前・パスワード・部署・役割のみ登録し、勤務地は未設定）
    @PostMapping("/user_edit/save")
    public String saveUser(@ModelAttribute("userForm") user_Entity form,
                           HttpSession session,
                           RedirectAttributes redirectAttributes) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        String targetId = form.getUserId() != null ? form.getUserId().trim() : "";
        form.setUserId(targetId);
        form.setWorkLocationId(null);

        if (targetId.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "ユーザIDを入力してください。");
            redirectAttributes.addFlashAttribute("userForm", form);
            return "redirect:/user_edit";
        }

        if (userRepository.existsById(targetId)) {
            redirectAttributes.addFlashAttribute("errorMessage", "既に使用されているIDです");
            redirectAttributes.addFlashAttribute("userForm", form);
            return "redirect:/user_edit";
        }

        LocalDateTime now = LocalDateTime.now();
        form.setCreatedAt(now);
        form.setUpdatedAt(now);
        userRepository.save(form);

        redirectAttributes.addFlashAttribute("successMessage", "ユーザを登録しました。");
        return "redirect:/user_edit";
    }

    // ユーザ編集（更新）処理
    @PostMapping("/user_edit/edit")
    public String editUser(@ModelAttribute("userForm") user_Entity form,
                           HttpSession session,
                           RedirectAttributes redirectAttributes) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        String targetId = form.getUserId() != null ? form.getUserId().trim() : "";
        user_Entity existing = targetId.isEmpty() ? null : userRepository.findById(targetId).orElse(null);

        if (existing == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "登録されていないIDです");
            redirectAttributes.addFlashAttribute("userForm", form);
            return "redirect:/user_edit";
        }

        LocalDateTime now = LocalDateTime.now();
        existing.setUserName(form.getUserName());
        if (form.getPassword() != null && !form.getPassword().isEmpty()) {
            existing.setPassword(form.getPassword());
        }
        if (form.getEmailAddress() != null) {
            existing.setEmailAddress(form.getEmailAddress());
        }
        if (form.getPhoneNumber() != null) {
            existing.setPhoneNumber(form.getPhoneNumber());
        }
        existing.setDepartmentId(form.getDepartmentId());
        if (form.getWorkLocationId() != null && !form.getWorkLocationId().isBlank()) {
            existing.setWorkLocationId(form.getWorkLocationId());
        }
        existing.setRoleId(form.getRoleId());
        existing.setUpdatedAt(now);
        userRepository.save(existing);

        redirectAttributes.addFlashAttribute("successMessage", "ユーザ情報を更新しました。");
        return "redirect:/user_edit";
    }

    // ユーザ削除処理（DDLの外部キー参照テーブルを先に削除）
    @PostMapping("/user_edit/delete")
    @Transactional
    public String deleteUser(@RequestParam("userId") String userId,
                             HttpSession session,
                             RedirectAttributes redirectAttributes) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        // 自分自身の削除を防止
        if (loginUser.getUserId().equals(userId)) {
            redirectAttributes.addFlashAttribute("errorMessage", "ログイン中のユーザ自身は削除できません。");
            return "redirect:/user_edit";
        }

        // 1. メールテーブル（送信・受信）
        entityManager.createNativeQuery("DELETE FROM massege WHERE sender_user_id = :uid OR receiver_user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();

        // 2. カレンダーテーブル
        entityManager.createNativeQuery("DELETE FROM calendar WHERE user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();

        // 3. 勤怠・就業時間管理テーブル（DDLに合わせて time_managiment / month_time_managiment）
        entityManager.createNativeQuery("DELETE FROM attendance_today WHERE user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();
        entityManager.createNativeQuery("DELETE FROM attendance WHERE user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();
        entityManager.createNativeQuery("DELETE FROM time_managiment WHERE user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();
        entityManager.createNativeQuery("DELETE FROM month_time_managiment WHERE user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();

        // 4. 最後に users テーブルから削除
        entityManager.createNativeQuery("DELETE FROM users WHERE user_id = :uid")
                .setParameter("uid", userId)
                .executeUpdate();

        redirectAttributes.addFlashAttribute("successMessage", "ユーザを削除しました。");
        return "redirect:/user_edit";
    }
}
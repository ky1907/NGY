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

import java.time.LocalDateTime;
import java.util.List;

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

    // ユーザ管理・登録画面（S0108）表示
    @GetMapping("/user_edit")
    public String showUserEdit(HttpSession session, Model model) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        model.addAttribute("loginUser", loginUser);

        List<user_Entity> userList = userRepository.findAll();
        model.addAttribute("userList", userList);
        model.addAttribute("userForm", new user_Entity());

        return "user_edit";
    }

    // ユーザ登録・更新処理
    @PostMapping("/user_edit/save")
    public String saveUser(@ModelAttribute("userForm") user_Entity form, HttpSession session) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        LocalDateTime now = LocalDateTime.now();
        user_Entity existing = userRepository.findById(form.getUserId()).orElse(null);

        if (existing == null) {
            // 新規登録時
            form.setCreatedAt(now);
            form.setUpdatedAt(now);
            userRepository.save(form);
        } else {
            // 更新時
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
            existing.setWorkLocationId(form.getWorkLocationId());
            existing.setRoleId(form.getRoleId());
            existing.setUpdatedAt(now);
            userRepository.save(existing);
        }

        return "redirect:/user_edit";
    }

    // ユーザ削除処理（DDLの外部キー参照テーブルを先に削除）
    @PostMapping("/user_edit/delete")
    @Transactional
    public String deleteUser(@RequestParam("userId") String userId, HttpSession session) {
        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (!isAdmin(loginUser)) return "redirect:/login";

        // 自分自身の削除を防止
        if (loginUser.getUserId().equals(userId)) {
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

        return "redirect:/user_edit";
    }
}
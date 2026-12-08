package com.example.ngy_kintai.Controller;

import com.example.ngy_kintai.Entity.attendance_Entity;
import com.example.ngy_kintai.Entity.attendance_today_Entity;
import com.example.ngy_kintai.Entity.month_time_management_Entity;
import com.example.ngy_kintai.Entity.time_management_Entity;
import com.example.ngy_kintai.Entity.user_Entity;
import com.example.ngy_kintai.Repository.attendance_Repository;
import com.example.ngy_kintai.Repository.month_time_management_Repository;
import com.example.ngy_kintai.Repository.time_management_Repository;
import com.example.ngy_kintai.Repository.user_Repository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Controller
public class working_timeController {

    @Autowired
    private user_Repository userRepository;

    @Autowired
    private attendance_Repository attendanceRepository;

    @Autowired
    private time_management_Repository timeManagementRepository;

    @Autowired
    private month_time_management_Repository monthTimeManagementRepository;

    @PersistenceContext
    private EntityManager entityManager;

    private List<Map<String, String>> fetchMasterList(String sql) {
        List<Map<String, String>> list = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(sql).getResultList();
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                Map<String, String> item = new LinkedHashMap<>();
                item.put("id", row[0].toString());
                item.put("name", row[1].toString());
                list.add(item);
            }
        }
        return list;
    }

    private String formatMinutesToHhMm(int totalMinutes) {
        int safeMinutes = Math.max(0, totalMinutes);
        int hours = safeMinutes / 60;
        int minutes = safeMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }

    private int calcEntryMinutes(attendance_Entity att) {
        if (att == null || att.getStartTime() == null || att.getEndTime() == null) {
            return 0;
        }
        long mins = Duration.between(att.getStartTime(), att.getEndTime()).toMinutes();
        return (int) Math.max(0L, mins);
    }

    @GetMapping("/working_time")
    public String showWorkingTime(
            @RequestParam(value = "yearMonth", required = false) String yearMonth,
            @RequestParam(value = "departmentId", required = false) String departmentId,
            @RequestParam(value = "workLocationId", required = false) String workLocationId,
            HttpSession session,
            Model model) {

        user_Entity loginUser = (user_Entity) session.getAttribute("loginUser");
        if (loginUser == null) return "redirect:/login";
        model.addAttribute("loginUser", loginUser);

        if (yearMonth == null || yearMonth.isEmpty()) {
            yearMonth = LocalDate.now().toString().substring(0, 7);
        }
        model.addAttribute("selectedYearMonth", yearMonth);
        model.addAttribute("selectedDepartment", departmentId);
        model.addAttribute("selectedWorkLocation", workLocationId);

        List<Map<String, String>> deptList = fetchMasterList(
                "SELECT department_id, department_name FROM department ORDER BY department_id");
        List<Map<String, String>> locList = fetchMasterList(
                "SELECT work_location_id, work_location_name FROM work_location ORDER BY work_location_id");
        model.addAttribute("deptList", deptList);
        model.addAttribute("locList", locList);

        List<user_Entity> userList = userRepository.findAll();

        if (departmentId != null && !departmentId.isEmpty()) {
            userList = userList.stream()
                    .filter(u -> departmentId.equals(u.getDepartmentId()))
                    .collect(Collectors.toList());
        }
        if (workLocationId != null && !workLocationId.isEmpty()) {
            userList = userList.stream()
                    .filter(u -> workLocationId.equals(u.getWorkLocationId()))
                    .collect(Collectors.toList());
        }

        model.addAttribute("userList", userList);

        YearMonth ym = YearMonth.parse(yearMonth);
        LocalDate startDate = ym.atDay(1);
        LocalDate endDate = ym.atEndOfMonth();
        int daysInMonth = ym.lengthOfMonth();
        model.addAttribute("daysInMonth", daysInMonth);

        List<attendance_Entity> allAttendance = attendanceRepository.findAll();

        Map<String, Map<LocalDate, List<attendance_Entity>>> userAttendanceListMap = new HashMap<>();
        Map<String, Map<LocalDate, Integer>> userDailyWorkedMinutesMap = new HashMap<>();
        Map<String, Map<LocalDate, String>> userDailyWorkedFormattedMap = new HashMap<>();
        Map<String, Integer> userTotalWorkedMinutesMap = new HashMap<>();
        Map<String, String> userTotalWorkedFormattedMap = new HashMap<>();

        Map<String, Map<LocalDate, time_management_Entity>> userMonthlyData = new HashMap<>();
        Map<String, month_time_management_Entity> monthlySummaryMap = new HashMap<>();

        for (user_Entity user : userList) {
            List<attendance_Entity> attList = allAttendance.stream()
                    .filter(att -> user.getUserId().equals(att.getUserId()) && att.getStartTime() != null)
                    .filter(att -> {
                        LocalDate workDay = att.getStartTime().toLocalDate();
                        return !workDay.isBefore(startDate) && !workDay.isAfter(endDate);
                    })
                    .sorted(Comparator.comparing(attendance_Entity::getStartTime))
                    .collect(Collectors.toList());

            Map<LocalDate, List<attendance_Entity>> attByDate = new LinkedHashMap<>();
            Map<LocalDate, Integer> dailyMinutesMap = new LinkedHashMap<>();
            Map<LocalDate, String> dailyFormattedMap = new LinkedHashMap<>();

            int userTotalMinutes = 0;

            for (attendance_Entity att : attList) {
                LocalDate workDay = att.getStartTime().toLocalDate();
                attByDate.computeIfAbsent(workDay, k -> new ArrayList<>()).add(att);

                int entryMins = calcEntryMinutes(att);
                int nextDayMins = dailyMinutesMap.getOrDefault(workDay, 0) + entryMins;
                dailyMinutesMap.put(workDay, nextDayMins);
                dailyFormattedMap.put(workDay, formatMinutesToHhMm(nextDayMins));

                userTotalMinutes += entryMins;
            }

            // 本日分として attendance_today に未退勤の出勤時刻がある場合は、出勤行に表示できるよう追加
            attendance_today_Entity today = entityManager.find(attendance_today_Entity.class, user.getUserId());
            if (today != null && today.getStartTime() != null && today.getEndTime() == null
                    && !"W03".equals(today.getWorkStatusId())) {
                LocalDate todayDate = today.getStartTime().toLocalDate();
                if (!todayDate.isBefore(startDate) && !todayDate.isAfter(endDate)) {
                    boolean alreadyInHistory = attList.stream()
                            .anyMatch(a -> today.getStartTime().equals(a.getStartTime()) && a.getEndTime() == null);
                    if (!alreadyInHistory) {
                        attendance_Entity openAtt = new attendance_Entity();
                        openAtt.setUserId(user.getUserId());
                        openAtt.setStartTime(today.getStartTime());
                        openAtt.setEndTime(null);
                        openAtt.setWorkStatusId(today.getWorkStatusId());
                        attByDate.computeIfAbsent(todayDate, k -> new ArrayList<>()).add(openAtt);
                        dailyFormattedMap.putIfAbsent(todayDate, formatMinutesToHhMm(dailyMinutesMap.getOrDefault(todayDate, 0)));
                    }
                }
            }

            userAttendanceListMap.put(user.getUserId(), attByDate);
            userDailyWorkedMinutesMap.put(user.getUserId(), dailyMinutesMap);
            userDailyWorkedFormattedMap.put(user.getUserId(), dailyFormattedMap);
            userTotalWorkedMinutesMap.put(user.getUserId(), userTotalMinutes);
            userTotalWorkedFormattedMap.put(user.getUserId(), formatMinutesToHhMm(userTotalMinutes));

            List<time_management_Entity> records = timeManagementRepository
                    .findByUserIdAndWorkDateBetweenOrderByWorkDateAsc(user.getUserId(), startDate, endDate);
            Map<LocalDate, time_management_Entity> dailyMap = new HashMap<>();
            for (time_management_Entity rec : records) {
                dailyMap.put(rec.getWorkDate(), rec);
            }
            userMonthlyData.put(user.getUserId(), dailyMap);

            month_time_management_Entity monthly = monthTimeManagementRepository
                    .findByUserIdAndTargetYearMonth(user.getUserId(), yearMonth)
                    .orElse(null);
            monthlySummaryMap.put(user.getUserId(), monthly);
        }

        model.addAttribute("userAttendanceListMap", userAttendanceListMap);
        model.addAttribute("userDailyWorkedMinutesMap", userDailyWorkedMinutesMap);
        model.addAttribute("userDailyWorkedFormattedMap", userDailyWorkedFormattedMap);
        model.addAttribute("userTotalWorkedMinutesMap", userTotalWorkedMinutesMap);
        model.addAttribute("userTotalWorkedFormattedMap", userTotalWorkedFormattedMap);
        model.addAttribute("userMonthlyData", userMonthlyData);
        model.addAttribute("monthlySummaryMap", monthlySummaryMap);

        return "working_time";
    }
}
package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class WorkTask {
    private Integer id;
    private Integer storeId;
    private Integer orderId;
    private Integer assignedTo;
    private Integer createdBy;
    private String title;
    private String description;
    private LocalDateTime dueAt;
    private String status;
    private LocalDateTime createdAt;

    public String getStatusLabel() {
        if ("done".equals(status)) {
            return "已完成";
        }
        if ("doing".equals(status)) {
            return "进行中";
        }
        return "待开始";
    }

    public String getStatusClass() {
        if ("done".equals(status)) {
            return "text-bg-success";
        }
        if ("doing".equals(status)) {
            return "text-bg-primary";
        }
        return "text-bg-secondary";
    }

    public String getDueText() {
        return dueAt == null ? "未设置" : dueAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    /** 对应模板里 t.due_at < now_utc 且未完成的「已逾期」 */
    public boolean isOverdue() {
        return dueAt != null && !"done".equals(status) && dueAt.isBefore(LocalDateTime.now());
    }

    /** 24 小时内到期 */
    public boolean isDueSoon() {
        return dueAt != null && !"done".equals(status)
                && java.time.Duration.between(LocalDateTime.now(), dueAt).getSeconds() < 86400
                && !isOverdue();
    }
}

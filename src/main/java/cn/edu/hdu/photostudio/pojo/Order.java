package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class Order {
    private Integer id;
    private String code;
    private Integer storeId;
    private Integer customerId;
    private Integer packageId;
    private String packageName;
    private Integer packagePrice;
    private Integer retouchQuota;
    private Boolean rawIncluded;
    private String packageDescription;
    private String appointmentStatus;
    private String appointmentNote;
    private LocalDateTime appointmentAt;
    private String stage;
    private Integer customerServiceId;
    private Integer photographerId;
    private Integer retoucherId;
    private String albumPasswordHash;
    private String albumPasswordCode;
    private Boolean albumPasswordUsed;
    private Boolean selectionLocked;
    private Boolean closed;
    private LocalDateTime createdAt;
    private Integer versionId;

    private static final DateTimeFormatter DOT = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm");
    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter DASH = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public String getPackagePriceYuan() {
        int p = packagePrice == null ? 0 : packagePrice;
        return String.format(java.util.Locale.ROOT, "%.2f", p / 100.0);
    }

    public String getAppointmentText() {
        return appointmentAt == null ? "待安排" : appointmentAt.format(DOT);
    }

    /** 模板里 strftime('%Y-%m-%d %H:%M') 的位置（预约信息、日程卡片） */
    public String getAppointmentDashText() {
        return appointmentAt == null ? "待安排" : appointmentAt.format(DASH);
    }

    public String getAppointmentInputValue() {
        return appointmentAt == null ? "" : appointmentAt.format(INPUT);
    }

    public String getAppointmentStatusLabel() {
        if ("cancelled".equals(appointmentStatus)) {
            return "已撤销";
        }
        if ("cancel_requested".equals(appointmentStatus)) {
            return "待工作人员确认撤销";
        }
        return "有效预约";
    }

    public String getAppointmentStatusClass() {
        if ("cancelled".equals(appointmentStatus)) {
            return "text-bg-danger";
        }
        if ("cancel_requested".equals(appointmentStatus)) {
            return "text-bg-warning";
        }
        return "text-bg-success";
    }

    /** 订单行上的阶段小标签样式：已结单 / 等待类 / 进行中 */
    public String getStageTagClass() {
        if (Boolean.TRUE.equals(closed)) {
            return "done";
        }
        if ("待首款".equals(stage) || "待拍摄".equals(stage)) {
            return "waiting";
        }
        return "progress";
    }

    public String getStateText() {
        return Boolean.TRUE.equals(closed) ? "已结单" : stage;
    }

    public String getArchiveText() {
        return Boolean.TRUE.equals(closed) ? "已归档" : "进行中";
    }

    /** 客户是否能自行改期/撤约的阶段判断 */
    public boolean isStageEditable() {
        return "拍摄中".equals(stage) || "待精修".equals(stage) || "待验收".equals(stage) || "已完结".equals(stage);
    }
}

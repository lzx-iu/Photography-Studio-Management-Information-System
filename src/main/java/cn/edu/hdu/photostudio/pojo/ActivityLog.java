package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class ActivityLog {
    private Integer id;
    private Integer orderId;
    private Integer actorId;
    private String actorRole;
    private String actorUsername;
    private String action;
    private String target;
    private String detail;
    private String result;
    private Integer httpStatus;
    private String ipAddress;
    private LocalDateTime createdAt;

    public String getCreatedSeconds() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    public boolean isSuccess() {
        return "success".equals(result);
    }

    public String getResultClass() {
        return isSuccess() ? "text-bg-success" : "text-bg-warning";
    }
}

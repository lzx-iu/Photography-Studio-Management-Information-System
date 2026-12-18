package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class AddonRequest {
    private Integer id;
    private Integer orderId;
    private Integer requestedCount;
    private String note;
    private String status;
    private Integer confirmedBy;
    private LocalDateTime createdAt;

    public String getStatusLabel() {
        if ("pending".equals(status)) {
            return "待客服确认";
        }
        if ("confirmed".equals(status)) {
            return "已确认";
        }
        return status;
    }

    public String getCreatedText() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}

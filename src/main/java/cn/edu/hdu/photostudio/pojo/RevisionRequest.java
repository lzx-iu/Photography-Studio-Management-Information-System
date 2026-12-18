package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class RevisionRequest {
    private Integer id;
    private Integer orderId;
    private Integer photoId;
    private Integer versionId;
    private Integer customerId;
    private String body;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public String getStatusLabel() {
        if ("pending".equals(status)) {
            return "待处理";
        }
        if ("processing".equals(status)) {
            return "处理中";
        }
        if ("done".equals(status)) {
            return "已完成";
        }
        return status;
    }

    public String getCreatedText() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}

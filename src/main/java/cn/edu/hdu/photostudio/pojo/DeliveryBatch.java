package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class DeliveryBatch {
    private Integer id;
    private Integer orderId;
    private Integer batchNo;
    private String status;
    private Integer confirmedBy;
    private LocalDateTime createdAt;

    public String getCreatedText() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}

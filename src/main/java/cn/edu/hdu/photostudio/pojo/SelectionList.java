package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class SelectionList {
    private Integer id;
    private Integer orderId;
    private Integer revision;
    private String status;
    private String reason;
    private Integer createdBy;
    private LocalDateTime createdAt;

    public String getCreatedText() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}

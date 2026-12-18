package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class Message {
    private Integer id;
    private Integer orderId;
    private Integer senderId;
    private Integer recipientId;
    private String body;
    private LocalDateTime createdAt;
    private LocalDateTime readAt;

    public String getCreatedText() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}

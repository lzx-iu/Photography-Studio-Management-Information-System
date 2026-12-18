package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CustomerAcceptance {
    private Integer id;
    private Integer orderId;
    private String status;
    private Integer acceptedBy;
    private LocalDateTime acceptedAt;
    private LocalDateTime updatedAt;

    public boolean isAccepted() {
        return "accepted".equals(status);
    }
}

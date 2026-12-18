package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Photo {
    private Integer id;
    private Integer orderId;
    private String code;
    private String originalPath;
    private String sha256;
    private LocalDateTime createdAt;
    private LocalDateTime deletedAt;

    /** 订单列表缩略图里的首字 */
    public String getInitial() {
        return code == null || code.isEmpty() ? "?" : code.substring(0, 1);
    }
}

package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class Annotation {
    private Integer id;
    private Integer orderId;
    private Integer photoId;
    private Integer versionId;
    private String kind;
    private String body;
    private Double x;
    private Double y;
    private String geometry;
    private String status;
    private Integer createdBy;
    private LocalDateTime createdAt;

    /** 模板里：坐标：{{x if x is not none else '整图'}} / {{y if y is not none else '—'}} */
    public String getXText() {
        return x == null ? "整图" : String.valueOf(x);
    }

    public String getYText() {
        return y == null ? "—" : String.valueOf(y);
    }

    public String getStatusLabel() {
        return "done".equals(status) ? "已处理" : "待处理";
    }

    public String getCreatedText() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}

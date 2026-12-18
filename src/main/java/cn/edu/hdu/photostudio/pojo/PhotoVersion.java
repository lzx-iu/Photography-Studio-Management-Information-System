package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Data
public class PhotoVersion {
    private Integer id;
    private Integer photoId;
    private Integer versionNo;
    private String kind;
    private String filePath;
    private String sha256;
    private Integer uploadedBy;
    private LocalDateTime createdAt;
    private Integer sourceVersionId;

    public String getKindLabel() {
        if (kind == null) {
            return "";
        }
        switch (kind) {
            case "original":
                return "原片";
            case "sample":
                return "样片";
            case "retouch":
                return "精修";
            case "revision":
                return "返修";
            default:
                return kind;
        }
    }

    public String getCreatedShort() {
        return createdAt == null ? "" : createdAt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"));
    }
}

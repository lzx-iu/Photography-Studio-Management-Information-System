package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

@Data
public class User {
    private Integer id;
    private String username;
    private String displayName;
    private String passwordHash;
    private String role;
    private Integer storeId;
    private Boolean active;
    private Boolean guideCompleted;

    /** 头像取名字首字，对应模板里的 current_user.display_name[:1] */
    public String getInitial() {
        return displayName == null || displayName.isEmpty() ? "" : displayName.substring(0, 1);
    }
}

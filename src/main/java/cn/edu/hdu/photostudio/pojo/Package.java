package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

@Data
public class Package {
    private Integer id;
    private Integer storeId;
    private String name;
    private Integer price;
    private Integer retouchQuota;
    private Boolean rawIncluded;
    private String description;
    private Boolean active;

    /** 金额以「分」存储，页面显示为元，保留两位小数（对应 Jinja 的 '%.2f'|format(price/100)） */
    public String getPriceYuan() {
        int p = price == null ? 0 : price;
        return String.format(java.util.Locale.ROOT, "%.2f", p / 100.0);
    }
}

package cn.edu.hdu.photostudio.pojo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Payment {
    private Integer id;
    private Integer orderId;
    private Integer sequence;
    private Integer amount;
    private String status;
    private LocalDateTime paidAt;
    private Integer confirmedBy;
    private String channel;
    private String providerRef;
    private Integer versionId;

    public String getSequenceLabel() {
        int s = sequence == null ? 0 : sequence;
        String[] names = {"首款", "二款", "尾款"};
        return s >= 1 && s <= 3 ? names[s - 1] : "款项" + s;
    }

    public String getAmountYuan() {
        int a = amount == null ? 0 : amount;
        return String.format(java.util.Locale.ROOT, "%.2f", a / 100.0);
    }

    public boolean isPaid() {
        return "paid".equals(status);
    }

    public String getStatusLabel() {
        return isPaid() ? "已到账" : "待到账";
    }

    public String getStatusClass() {
        return isPaid() ? "text-bg-success" : "text-bg-warning";
    }
}

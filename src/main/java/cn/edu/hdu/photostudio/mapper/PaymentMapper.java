package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.Payment;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface PaymentMapper {

    List<Payment> listByOrder(Integer orderId);

    List<Payment> listByStore(Integer storeId);

    Payment findByOrderAndSequence(@Param("orderId") Integer orderId, @Param("sequence") Integer sequence);

    int insert(Payment payment);

    int confirm(@Param("id") Integer id,
                @Param("amount") Integer amount,
                @Param("channel") String channel,
                @Param("confirmedBy") Integer confirmedBy,
                @Param("paidAt") LocalDateTime paidAt);
}

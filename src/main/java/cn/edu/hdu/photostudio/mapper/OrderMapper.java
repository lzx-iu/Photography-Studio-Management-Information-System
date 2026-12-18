package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.Order;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderMapper {

    Order findById(Integer id);

    /** 可见订单：按门店 + 角色过滤，对应原 visible_orders() */
    List<Order> listVisible(@Param("storeId") Integer storeId, @Param("role") String role, @Param("uid") Integer uid);

    int insert(Order order);

    int updateStage(@Param("id") Integer id, @Param("stage") String stage);

    int updateAssignments(@Param("id") Integer id,
                          @Param("serviceId") Integer serviceId,
                          @Param("photographerId") Integer photographerId,
                          @Param("retoucherId") Integer retoucherId);

    int updateAlbumPassword(@Param("id") Integer id,
                            @Param("hash") String hash,
                            @Param("code") String code,
                            @Param("used") Boolean used);

    int updateAlbumUsed(@Param("id") Integer id, @Param("used") Boolean used);

    int updateAppointment(@Param("id") Integer id,
                          @Param("appointmentAt") LocalDateTime appointmentAt,
                          @Param("note") String note,
                          @Param("status") String status);

    int updateSelectionLocked(@Param("id") Integer id, @Param("locked") Boolean locked);

    int updateSelectionLockedAndStage(@Param("id") Integer id,
                                      @Param("locked") Boolean locked,
                                      @Param("stage") String stage);

    int updateClosed(@Param("id") Integer id, @Param("closed") Boolean closed, @Param("stage") String stage);

    /** 用于并发冲突模拟：version_id 乐观锁字段 +1 */
    int touchVersion(@Param("id") Integer id);
}

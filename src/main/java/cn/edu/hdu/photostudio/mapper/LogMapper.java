package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.ActivityLog;
import cn.edu.hdu.photostudio.pojo.Message;
import cn.edu.hdu.photostudio.pojo.WorkTask;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 操作日志、工作任务、站内消息 */
public interface LogMapper {

    int insert(ActivityLog log);

    List<ActivityLog> listByOrder(Integer orderId);

    List<ActivityLog> listRecentByStore(@Param("storeId") Integer storeId, @Param("limit") Integer limit);

    List<ActivityLog> search(@Param("storeId") Integer storeId,
                             @Param("role") String role,
                             @Param("username") String username,
                             @Param("action") String action,
                             @Param("start") LocalDateTime start,
                             @Param("end") LocalDateTime end,
                             @Param("limit") Integer limit);

    List<WorkTask> listTasksByAssignee(Integer userId);

    List<WorkTask> listTasksByStore(@Param("storeId") Integer storeId, @Param("limit") Integer limit);

    WorkTask findTask(Integer id);

    int insertTask(WorkTask task);

    int updateTaskStatus(@Param("id") Integer id, @Param("status") String status);

    List<Message> listMessages(Integer orderId);

    int insertMessage(Message message);
}

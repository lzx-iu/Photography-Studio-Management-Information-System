package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.PhotoVersion;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PhotoVersionMapper {

    PhotoVersion findById(Integer id);

    List<PhotoVersion> listByPhoto(Integer photoId);

    List<PhotoVersion> listByOrder(Integer orderId);

    Integer maxVersionNo(Integer photoId);

    int insert(PhotoVersion version);

    /** 某订单下是否存在指定类型的版本（精修/返修） */
    int countByOrderAndKinds(@Param("orderId") Integer orderId, @Param("kinds") List<String> kinds);

    /** 某订单下已具备指定类型版本的 photo_id 集合 */
    List<Integer> photoIdsWithKind(@Param("orderId") Integer orderId, @Param("kinds") List<String> kinds);

    /** 用于「返修完成」校验：是否存在以指定版本为来源的新返修版本 */
    int countRevisionFrom(@Param("photoId") Integer photoId, @Param("sourceVersionId") Integer sourceVersionId);
}

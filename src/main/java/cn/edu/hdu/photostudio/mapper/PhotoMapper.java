package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.Photo;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PhotoMapper {

    Photo findById(Integer id);

    Photo findLiveByOrderAndCode(@Param("orderId") Integer orderId, @Param("code") String code);

    List<Photo> listLiveByOrder(Integer orderId);

    List<Photo> listByStore(Integer storeId);

    int insert(Photo photo);

    int updateOriginal(@Param("id") Integer id, @Param("originalPath") String originalPath, @Param("sha256") String sha256);
}

package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.Package;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PackageMapper {

    Package findById(Integer id);

    Package findInStore(@Param("id") Integer id, @Param("storeId") Integer storeId);

    List<Package> listByStore(Integer storeId);

    List<Package> listActiveByStore(Integer storeId);

    int insert(Package pkg);

    int updateActive(@Param("id") Integer id, @Param("active") Boolean active);
}

package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.User;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface UserMapper {

    User findById(Integer id);

    User findByUsername(String username);

    List<User> listByStore(Integer storeId);

    User findActiveByRole(@Param("storeId") Integer storeId, @Param("role") String role, @Param("id") Integer id);

    int countAll();

    int insert(User user);

    int updateGuideCompleted(@Param("id") Integer id, @Param("guideCompleted") Boolean guideCompleted);
}

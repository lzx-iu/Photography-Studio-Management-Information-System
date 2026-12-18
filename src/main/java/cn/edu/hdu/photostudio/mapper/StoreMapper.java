package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.Store;
import cn.edu.hdu.photostudio.pojo.User;

import java.util.List;

public interface StoreMapper {

    Store findFirst();

    int insert(Store store);

    int countUsers();

    int insertUser(User user);

    List<User> listAllUsers();
}

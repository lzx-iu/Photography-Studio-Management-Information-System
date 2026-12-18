package cn.edu.hdu.photostudio.service;

import cn.edu.hdu.photostudio.mapper.PackageMapper;
import cn.edu.hdu.photostudio.mapper.StoreMapper;
import cn.edu.hdu.photostudio.mapper.UserMapper;
import cn.edu.hdu.photostudio.pojo.Package;
import cn.edu.hdu.photostudio.pojo.Store;
import cn.edu.hdu.photostudio.pojo.User;
import cn.edu.hdu.photostudio.util.Passwords;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 演示数据初始化，对应 app/seed.py 的 seed_demo()：
 * 首次启动且库里没有门店时，写入总店、6 个演示账号和两个套餐。
 */
@Service
public class SeedService {

    private final StoreMapper storeMapper;
    private final UserMapper userMapper;
    private final PackageMapper packageMapper;

    public SeedService(StoreMapper storeMapper, UserMapper userMapper, PackageMapper packageMapper) {
        this.storeMapper = storeMapper;
        this.userMapper = userMapper;
        this.packageMapper = packageMapper;
    }

    @Bean
    public ApplicationRunner seedRunner() {
        return args -> seedDemo();
    }

    @Transactional
    public void seedDemo() {
        if (storeMapper.findFirst() != null) {
            return;
        }
        Store store = new Store();
        store.setName("总店");
        storeMapper.insert(store);

        String[][] accounts = {
                {"admin", "管理员", "admin"},
                {"service", "客服", "service"},
                {"retoucher", "修图师", "retoucher"},
                {"photographer", "摄影师", "photographer"},
                {"customer1", "客户一", "customer"},
                {"customer2", "客户二", "customer"},
        };
        for (String[] a : accounts) {
            User u = new User();
            u.setUsername(a[0]);
            u.setDisplayName(a[1]);
            u.setRole(a[2]);
            u.setStoreId(store.getId());
            u.setActive(true);
            u.setGuideCompleted(false);
            u.setPasswordHash(Passwords.hash("Studio123!"));
            storeMapper.insertUser(u);
        }

        Package p1 = new Package();
        p1.setStoreId(store.getId());
        p1.setName("典藏写真");
        p1.setPrice(298000);
        p1.setRetouchQuota(12);
        p1.setRawIncluded(true);
        p1.setDescription("");
        p1.setActive(true);
        packageMapper.insert(p1);

        Package p2 = new Package();
        p2.setStoreId(store.getId());
        p2.setName("轻享写真");
        p2.setPrice(158000);
        p2.setRetouchQuota(8);
        p2.setRawIncluded(false);
        p2.setDescription("");
        p2.setActive(true);
        packageMapper.insert(p2);
    }
}

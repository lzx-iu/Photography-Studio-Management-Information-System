package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.AddonRequest;
import cn.edu.hdu.photostudio.pojo.DeliveryBatch;
import cn.edu.hdu.photostudio.pojo.DeliveryItem;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 加购申请与最终交付批次 */
public interface DeliveryMapper {

    List<AddonRequest> listAddons(Integer orderId);

    AddonRequest findAddon(Integer id);

    int insertAddon(AddonRequest addon);

    int confirmAddon(@Param("id") Integer id, @Param("confirmedBy") Integer confirmedBy);

    int sumConfirmedAddons(Integer orderId);

    List<DeliveryBatch> listBatches(Integer orderId);

    DeliveryBatch findLatestConfirmed(Integer orderId);

    Integer maxBatchNo(Integer orderId);

    int insertBatch(DeliveryBatch batch);

    List<DeliveryItem> listItems(Integer batchId);

    int insertItem(DeliveryItem item);

    List<Integer> listDeliveredVersionIds(Integer orderId);

    int countVersionInConfirmedBatch(@Param("orderId") Integer orderId, @Param("versionId") Integer versionId);
}

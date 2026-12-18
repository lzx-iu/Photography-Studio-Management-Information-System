package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.SelectionItem;
import cn.edu.hdu.photostudio.pojo.SelectionList;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SelectionMapper {

    SelectionList findById(Integer id);

    List<SelectionList> listByOrder(Integer orderId);

    SelectionList findLatest(Integer orderId);

    SelectionList findLatestLocked(Integer orderId);

    Integer maxRevision(Integer orderId);

    int insertList(SelectionList list);

    int insertItem(@Param("selectionId") Integer selectionId, @Param("photoId") Integer photoId);

    List<SelectionItem> listItems(Integer selectionId);

    int updateStatus(@Param("id") Integer id, @Param("status") String status, @Param("reason") String reason);
}

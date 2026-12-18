package cn.edu.hdu.photostudio.mapper;

import cn.edu.hdu.photostudio.pojo.Annotation;
import cn.edu.hdu.photostudio.pojo.CustomerAcceptance;
import cn.edu.hdu.photostudio.pojo.RevisionRequest;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 批注、返修申请、客户验收：审核环节相关的表放在一起 */
public interface ReviewMapper {

    List<Annotation> listAnnotations(Integer orderId);

    int insertAnnotation(Annotation annotation);

    Annotation findAnnotation(Integer id);

    int updateAnnotationStatus(@Param("id") Integer id, @Param("status") String status);

    List<RevisionRequest> listRevisions(Integer orderId);

    RevisionRequest findRevision(Integer id);

    int insertRevision(RevisionRequest revision);

    int updateRevisionStatus(@Param("id") Integer id, @Param("status") String status);

    int countRevisionsNotDone(Integer orderId);

    CustomerAcceptance findAcceptance(Integer orderId);

    int insertAcceptance(CustomerAcceptance acceptance);

    int updateAcceptance(@Param("orderId") Integer orderId,
                         @Param("status") String status,
                         @Param("acceptedBy") Integer acceptedBy,
                         @Param("acceptedAt") LocalDateTime acceptedAt);
}

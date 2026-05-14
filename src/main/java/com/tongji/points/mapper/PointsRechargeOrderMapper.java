package com.tongji.points.mapper;

import com.tongji.points.model.PointsRechargeOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface PointsRechargeOrderMapper {

    int insert(PointsRechargeOrder order);

    PointsRechargeOrder findByOrderNo(@Param("orderNo") String orderNo);

    PointsRechargeOrder findById(@Param("id") Long id);

    int updateStatus(@Param("id") Long id,
            @Param("status") String status,
            @Param("msgStatus") String msgStatus,
            @Param("payTime") String payTime);

    int updateStatusAndMsg(@Param("id") Long id,
            @Param("status") String status,
            @Param("msgStatus") String msgStatus);

    int updateStatusPaid(@Param("orderNo") String orderNo);

    List<PointsRechargeOrder> findByUserId(@Param("userId") Long userId,
            @Param("offset") int offset,
            @Param("limit") int limit);
}

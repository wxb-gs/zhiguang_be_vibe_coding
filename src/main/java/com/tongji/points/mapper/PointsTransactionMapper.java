package com.tongji.points.mapper;

import com.tongji.points.model.PointsTransaction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface PointsTransactionMapper {

    int insert(PointsTransaction transaction);

    int countTodayByUserAndBizType(@Param("userId") Long userId,
            @Param("bizType") String bizType,
            @Param("todayStart") String todayStart);

    List<PointsTransaction> findByUserId(@Param("userId") Long userId,
            @Param("offset") int offset,
            @Param("limit") int limit);

    int existsByBizId(@Param("bizId") String bizId, @Param("changeType") String changeType);
}

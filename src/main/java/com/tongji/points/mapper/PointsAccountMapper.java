package com.tongji.points.mapper;

import com.tongji.points.model.PointsAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PointsAccountMapper {

    PointsAccount findByUserId(@Param("userId") Long userId);

    int insert(PointsAccount account);

    int deductPoints(@Param("userId") Long userId, @Param("amount") Integer amount, @Param("currentVersion") Integer currentVersion);

    int addPoints(@Param("userId") Long userId, @Param("amount") Integer amount, @Param("currentVersion") Integer currentVersion);
}

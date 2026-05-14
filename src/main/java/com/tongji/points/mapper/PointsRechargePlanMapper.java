package com.tongji.points.mapper;

import com.tongji.points.model.PointsRechargePlan;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface PointsRechargePlanMapper {

    List<PointsRechargePlan> findAllActive();

    PointsRechargePlan findById(@org.apache.ibatis.annotations.Param("id") Long id);
}

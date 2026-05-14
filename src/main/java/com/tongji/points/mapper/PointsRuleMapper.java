package com.tongji.points.mapper;

import com.tongji.points.model.PointsRule;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PointsRuleMapper {

    PointsRule findByRuleCode(@Param("ruleCode") String ruleCode);
}

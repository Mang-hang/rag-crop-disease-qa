package com.nongda.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.nongda.entity.QaRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 问答台账的数据访问接口。
 * 继承 BaseMapper 自动获得增删改查；只有统计类聚合查询需要手写 @Select。
 *
 * 聚合结果返回 Map 而不是实体：列名（d / cnt / module）跟实体字段对不上，
 * 前端要的就是 { 标签, 数量 } 这种键值对。
 */
@Mapper
public interface QaRecordMapper extends BaseMapper<QaRecord> {

    /** 最近 N 天每天问了多少次：返回 [{d: 2026-11-05, cnt: 12}, ...] */
    @Select("""
            SELECT DATE_FORMAT(create_time, '%Y-%m-%d') AS d, COUNT(*) AS cnt
            FROM t_qa_record
            WHERE create_time >= DATE_SUB(CURDATE(), INTERVAL #{days} DAY)
            GROUP BY DATE_FORMAT(create_time, '%Y-%m-%d')
            ORDER BY d
            """)
    List<Map<String, Object>> countByDay(@Param("days") int days);

    /** 按模块分组：返回 [{module: free, cnt: 30}, ...] */
    @Select("""
            SELECT module, COUNT(*) AS cnt
            FROM t_qa_record
            GROUP BY module
            ORDER BY cnt DESC
            """)
    List<Map<String, Object>> countByModule();

    /** 图片提问有多少条（image_url 非空） */
    @Select("SELECT COUNT(*) FROM t_qa_record WHERE image_url IS NOT NULL")
    long countImage();

    /** 今天问了多少次 */
    @Select("SELECT COUNT(*) FROM t_qa_record WHERE DATE(create_time) = CURDATE()")
    long countToday();

    /** 提问最多的前 N 个用户：返回 [{user_id: 9, cnt: 20}, ...] */
    @Select("""
            SELECT user_id, COUNT(*) AS cnt
            FROM t_qa_record
            GROUP BY user_id
            ORDER BY cnt DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> topUsers(@Param("limit") int limit);
}

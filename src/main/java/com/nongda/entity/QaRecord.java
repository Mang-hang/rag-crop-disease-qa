package com.nongda.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 问答台账：对应表 t_qa_record。
 *
 * 和 SPRING_AI_CHAT_MEMORY 的分工：
 *   前者是框架的记忆（喂给模型看，结构固定），后者是业务台账（给后台、统计、AI 查库工具看）。
 * 每次问答成功 / 失败都往里插一条。
 */
@Data
@TableName("t_qa_record")
public class QaRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 提问用户 id，来自拦截器放进 request 的 userId */
    private Long userId;

    /** 场景 key：crop / pest / farm / soil / ocr / free */
    private String module;

    /** 查询类型：chat 文字提问、identify 图片识别、ocr 文字识别 */
    private String type;

    /** 提问内容；图片类查询存文件名 */
    private String question;

    /** 回答内容；OCR 存识别出的整段文字 */
    private String answer;

    /** 上传图片的相对路径（identify / ocr 时有值），可通过 /files/** 访问 */
    private String imageUrl;

    /** 是否成功：true 成功，false 失败 */
    private Boolean success;

    /** 失败原因，成功时为空 */
    private String errorMsg;

    /** 提问时间，由数据库 DEFAULT CURRENT_TIMESTAMP 填，应用层不赋值 */
    private LocalDateTime createTime;

    /**
     * 展示用字段：提问人的登录名。
     * 表里没有这一列，@TableField(exist = false) 告诉 MyBatis-Plus 别把它拼进 SQL，
     * 由后台查询时批量查 user 表补上。
     */
    @TableField(exist = false)
    private String username;
}

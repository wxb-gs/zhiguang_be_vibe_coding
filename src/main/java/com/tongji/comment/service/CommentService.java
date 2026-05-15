package com.tongji.comment.service;

import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.api.dto.CommentListResponse;

public interface CommentService {

    /** 发表评论，返回评论 ID */
    long create(long userId, long knowpostId, CommentCreateRequest request);

    /** 查询评论列表（游标分页），返回列表响应含 cursor */
    CommentListResponse list(Long knowpostId, Long currentUserId, String sort, int limit, Long cursor);

    /** 删除评论（作者本人） */
    void delete(long userId, long commentId);

    /** 删除评论（知文作者） */
    void deleteByPostAuthor(long userId, long commentId);

    /** 点赞 */
    void like(long userId, long commentId);

    /** 取消点赞 */
    void unlike(long userId, long commentId);

    /** 举报 */
    void report(long reporterId, long commentId, String reason);

    /** 置顶 */
    void pin(long userId, long commentId, boolean isPinned);

    /** 审核通过 */
    void approve(long commentId);

    /** 审核拒绝 */
    void reject(long commentId);
}

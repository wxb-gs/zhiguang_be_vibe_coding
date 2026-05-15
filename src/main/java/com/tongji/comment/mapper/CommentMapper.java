package com.tongji.comment.mapper;

import com.tongji.comment.model.Comment;
import com.tongji.comment.model.CommentRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.MapKey;

import java.util.List;
import java.util.Map;

@Mapper
public interface CommentMapper {

    int insert(Comment comment);

    Comment findById(@Param("id") Long id);

    List<CommentRow> listByKnowpost(
            @Param("knowpostId") Long knowpostId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @MapKey("id")
    Map<Long, Map<String, Object>> listRowsByKnowpost(
            @Param("knowpostId") Long knowpostId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    int softDelete(@Param("id") Long id, @Param("userId") Long userId);

    int softDeleteByPostAuthor(@Param("id") Long id, @Param("knowpostId") Long knowpostId);

    int updateStatus(@Param("id") Long id, @Param("status") String status);

    int pin(@Param("id") Long id, @Param("isPinned") Boolean isPinned);

    int updateLikeCount(@Param("id") Long id, @Param("likeCount") Integer likeCount);

    int batchUpdateLikeCount(@Param("list") List<Comment> list);

    List<Comment> listRecentActive(@Param("sinceMinutes") int sinceMinutes);

    // ---- comment_like ----

    int insertLike(@Param("id") Long id,
                   @Param("commentId") Long commentId,
                   @Param("userId") Long userId);

    int deleteLike(@Param("commentId") Long commentId,
                   @Param("userId") Long userId);

    int existsLike(@Param("commentId") Long commentId,
                   @Param("userId") Long userId);

    List<Long> listLikedCommentIds(@Param("commentIds") List<Long> commentIds,
                                    @Param("userId") Long userId);

    int countLikes(@Param("commentId") Long commentId);

    List<CommentRow> listByKnowpostHot(
            @Param("knowpostId") Long knowpostId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    // ---- comment_report ----

    int insertReport(@Param("id") Long id,
                     @Param("commentId") Long commentId,
                     @Param("reporterId") Long reporterId,
                     @Param("reason") String reason);

    int existsReport(@Param("commentId") Long commentId,
                     @Param("reporterId") Long reporterId);

    int countConfirmedViolations(@Param("userId") Long userId);

    int countRecentApproved(@Param("userId") Long userId,
                            @Param("limit") int limit);

    Long getKnowpostAuthorId(@Param("knowpostId") Long knowpostId);
}

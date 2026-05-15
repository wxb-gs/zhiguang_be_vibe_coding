package com.tongji.comment.service;

import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.mapper.CommentMapper;
import com.tongji.comment.model.Comment;
import com.tongji.comment.moderation.ModerationService;
import com.tongji.counter.event.CounterEventProducer;
import com.tongji.comment.service.impl.CommentServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.SetOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommentServiceTest {

    @Mock
    private CommentMapper mapper;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private CounterEventProducer counterEventProducer;
    @Mock
    private ModerationService moderationService;

    private CommentServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CommentServiceImpl(mapper, redis, new ObjectMapper(),
                counterEventProducer, moderationService);
    }

    @Test
    void shouldCreateCommentAsPendingReviewForNormalUser() {
        when(moderationService.determineInitialStatus(anyLong())).thenReturn("PENDING_REVIEW");

        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOps = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zSetOps);
        when(zSetOps.add(anyString(), anyString(), anyDouble())).thenReturn(true);
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(true);

        CommentCreateRequest req = new CommentCreateRequest("{\"blocks\":[{\"type\":\"text\",\"content\":\"hi\"}]}");
        long id = service.create(1L, 100L, req);

        verify(mapper).insert(any(Comment.class));
        verify(counterEventProducer, never()).publish(any());
    }

    @Test
    void shouldLikeComment() {
        Comment c = Comment.builder()
                .id(10L)
                .knowpostId(100L)
                .userId(200L)
                .content("test")
                .likeCount(0)
                .status("APPROVED")
                .isPinned(false)
                .build();

        when(mapper.findById(10L)).thenReturn(c);
        when(mapper.existsLike(10L, 1L)).thenReturn(0);

        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valOps);

        @SuppressWarnings("unchecked")
        SetOperations<String, String> setOps = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);

        @SuppressWarnings("unchecked")
        ZSetOperations<String, String> zSetOps = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zSetOps);

        service.like(1L, 10L);

        verify(mapper).insertLike(anyLong(), eq(10L), eq(1L));
        verify(valOps).increment("cmt:like:cnt:10");
    }
}

package com.tongji.comment.mapper;

import com.tongji.comment.model.Comment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class CommentMapperTest {

    @Autowired
    private CommentMapper mapper;

    @Test
    void shouldInsertAndFindComment() {
        Comment c = Comment.builder()
                .id(1L)
                .knowpostId(100L)
                .userId(200L)
                .content("{\"blocks\":[{\"type\":\"text\",\"content\":\"hello\"}]}")
                .likeCount(0)
                .status("APPROVED")
                .isPinned(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        mapper.insert(c);
        Comment found = mapper.findById(1L);
        assertNotNull(found);
        assertEquals(100L, found.getKnowpostId());
        assertEquals("APPROVED", found.getStatus());
    }

    @Test
    void shouldSoftDelete() {
        Comment c = Comment.builder()
                .id(2L)
                .knowpostId(101L)
                .userId(201L)
                .content("test")
                .likeCount(0)
                .status("APPROVED")
                .isPinned(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        mapper.insert(c);
        int affected = mapper.softDelete(2L, 201L);
        assertEquals(1, affected);
    }

    @Test
    void shouldInsertAndCheckLike() {
        mapper.insertLike(3L, 1L, 200L);
        int exists = mapper.existsLike(1L, 200L);
        assertEquals(1, exists);

        int notExists = mapper.existsLike(1L, 999L);
        assertEquals(0, notExists);

        mapper.deleteLike(1L, 200L);
        exists = mapper.existsLike(1L, 200L);
        assertEquals(0, exists);
    }
}

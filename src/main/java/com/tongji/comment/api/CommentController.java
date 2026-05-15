package com.tongji.comment.api;

import com.tongji.auth.token.JwtService;
import com.tongji.comment.api.dto.CommentCreateRequest;
import com.tongji.comment.api.dto.CommentListResponse;
import com.tongji.comment.api.dto.CommentReportRequest;
import com.tongji.comment.service.CommentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Validated
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;
    private final JwtService jwtService;

    @PostMapping("/knowposts/{postId}/comments")
    public ResponseEntity<Long> create(@PathVariable("postId") long postId,
                                        @Valid @RequestBody CommentCreateRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        long id = commentService.create(userId, postId, request);
        return ResponseEntity.ok(id);
    }

    @GetMapping("/knowposts/{postId}/comments")
    public CommentListResponse list(@PathVariable("postId") long postId,
                                     @RequestParam(value = "sort", defaultValue = "hot") String sort,
                                     @RequestParam(value = "limit", defaultValue = "20") int limit,
                                     @RequestParam(value = "cursor", required = false) Long cursor,
                                     @AuthenticationPrincipal Jwt jwt) {
        Long currentUserId = null;
        if (jwt != null) {
            currentUserId = jwtService.extractUserId(jwt);
        }
        int l = Math.min(Math.max(limit, 1), 50);
        return commentService.list(postId, currentUserId, sort, l, cursor);
    }

    @DeleteMapping("/comments/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") long id,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.delete(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/comments/{id}/like")
    public ResponseEntity<Void> like(@PathVariable("id") long id,
                                      @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.like(userId, id);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/comments/{id}/like")
    public ResponseEntity<Void> unlike(@PathVariable("id") long id,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.unlike(userId, id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/comments/{id}/report")
    public ResponseEntity<Void> report(@PathVariable("id") long id,
                                        @Valid @RequestBody CommentReportRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.report(userId, id, request.reason());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/comments/{id}/pin")
    public ResponseEntity<Void> pin(@PathVariable("id") long id,
                                     @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.pin(userId, id, true);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/comments/{id}/pin")
    public ResponseEntity<Void> unpin(@PathVariable("id") long id,
                                       @AuthenticationPrincipal Jwt jwt) {
        long userId = jwtService.extractUserId(jwt);
        commentService.pin(userId, id, false);
        return ResponseEntity.ok().build();
    }
}

package com.tongji.comment.api.dto;

import jakarta.validation.constraints.NotBlank;

public record CommentReportRequest(
        @NotBlank String reason
) {}

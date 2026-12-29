package com.ticketing.catalog.web.dto;

import java.util.List;

public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages, boolean first, boolean last) {
    public static <T> PageResponse<T> of(List<T> content, int page, int size, long total) {
        int pages = size <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size);
        return new PageResponse<>(content, page, size, total, pages, page == 0, page + 1 >= pages);
    }
}

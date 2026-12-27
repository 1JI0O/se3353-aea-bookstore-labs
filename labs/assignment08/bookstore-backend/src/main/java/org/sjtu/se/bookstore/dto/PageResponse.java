package org.sjtu.se.bookstore.dto;

import java.util.List;

/** One page of a server-side paged query; page numbers start at 1. */
public record PageResponse<T>(List<T> content, long total, int page, int size) {
}

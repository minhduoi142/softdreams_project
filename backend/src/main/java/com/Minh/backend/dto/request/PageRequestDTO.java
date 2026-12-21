package com.Minh.backend.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@Getter
@Setter
@NoArgsConstructor
public class PageRequestDTO {

    @Min(value = 0, message = "Page index must be greater than or equal to 0")
    private int page = 0;

    @Min(value = 1, message = "Page size must be at least 1")
    @Max(value = 100, message = "Page size must not exceed 100")
    private int size = 10;

    private String sortBy = "createdAt";

    @Pattern(regexp = "(?i)^(asc|desc)$", message = "Sort direction must be 'asc' or 'desc'")
    private String sortDir = "desc";

    public Pageable toPageable() {
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;
        String safeSortBy = (sortBy == null || sortBy.isBlank()) ? "createdAt" : sortBy.trim();
        return PageRequest.of(page, size, Sort.by(direction, safeSortBy));
    }
}

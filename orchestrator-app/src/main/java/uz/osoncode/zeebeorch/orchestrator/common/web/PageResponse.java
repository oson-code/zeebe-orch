package uz.osoncode.zeebeorch.orchestrator.common.web;

import java.util.List;

/**
 * One page of a list.
 *
 * @param content       the rows.
 * @param totalElements rows on all pages.
 */
public record PageResponse<T>(List<T> content, long totalElements) {
}

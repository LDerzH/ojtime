package com.ojtime.web.plan.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.dto.BoardVO;
import com.ojtime.web.plan.service.PlanBoardService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 教练掌握表（方案 §3.3 ⑧）：JSON 数据接口 + CSV 全量导出，权限 plan.board.view。
 */
@RestController
public class PlanBoardController {

    private final PlanBoardService boardService;

    public PlanBoardController(PlanBoardService boardService) {
        this.boardService = boardService;
    }

    /** 掌握表：学生分页，知识点列与列统计全量。 */
    @GetMapping("/api/admin/classes/{classId}/board")
    public ApiResult<BoardVO> board(@PathVariable Long classId,
                                    @RequestParam(required = false) List<Long> kpIds,
                                    @RequestParam(required = false) String studentKeyword,
                                    @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return ApiResult.ok(boardService.board(classId, kpIds, studentKeyword, page, size));
    }

    /** 掌握表 CSV 导出（不分页，UTF-8 BOM，前端 blob 下载）。 */
    @GetMapping("/api/admin/classes/{classId}/board.csv")
    public ResponseEntity<byte[]> boardCsv(@PathVariable Long classId) {
        byte[] body = boardService.boardCsv(classId);
        String filename = "kp-board-class" + classId + "-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(body);
    }
}

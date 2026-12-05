package com.swhackathon.peggi.controller;

import com.swhackathon.peggi.dto.CollegeResponse;
import com.swhackathon.peggi.service.SuwonNaviService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "캠퍼스 길찾기", description = "수원대 캠퍼스 건물 목록과 건물 사이 이동 시간")
@RestController
@RequiredArgsConstructor
@RequestMapping("suwon-navi")
public class SuwonNaviController {
    private final SuwonNaviService suwonNaviService;

    @Operation(summary = "건물 목록")
    @GetMapping("/colleges")
    public ResponseEntity<CollegeResponse> getBuildingVariables() {
        return ResponseEntity.ok(suwonNaviService.getColleges());
    }

    @Operation(summary = "두 건물 사이 이동 시간",
            description = "출발 건물과 도착 건물을 차례로 넣습니다(예: ?buildings=A&buildings=B). 경로가 없으면 400 을 돌려줍니다.")
    @GetMapping
    public ResponseEntity<Object> getPathTime(
            @Parameter(description = "출발 건물, 도착 건물 순서의 건물 이름 두 개") @RequestParam List<String> buildings) {
        return suwonNaviService.calculatePathTime(buildings);
    }

}

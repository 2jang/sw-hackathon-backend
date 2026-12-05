package com.swhackathon.peggi.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** API 문서 화면(Scalar, resources/docs/scalar.html). 내용은 springdoc 이 만드는 /v3/api-docs 다. */
@Hidden
@RestController
public class DocsController {

    private static final Resource SCALAR_PAGE = new ClassPathResource("docs/scalar.html");

    @GetMapping(value = "/docs", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<Resource> docs() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(SCALAR_PAGE);
    }
}

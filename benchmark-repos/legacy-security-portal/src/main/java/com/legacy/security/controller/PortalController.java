package com.legacy.security.controller;

import com.legacy.security.service.DocumentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PortalController {

    private final DocumentService documentService;

    public PortalController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping("/public/ping")
    public Map<String, String> ping() {
        return Collections.singletonMap("status", "ok");
    }

    @GetMapping("/docs")
    public List<String> docs() {
        return documentService.listDocuments();
    }

    @PostMapping("/docs/export")
    public ResponseEntity<Map<String, String>> export(@Valid @RequestBody ExportRequest request) {
        String result = documentService.exportDocument(request.getName());
        return ResponseEntity.ok(Collections.singletonMap("result", result));
    }

    @GetMapping("/admin/audit")
    public Map<String, String> audit() {
        return Collections.singletonMap("audit", "enabled");
    }

    public static class ExportRequest {

        @NotBlank
        private String name;

        public ExportRequest() {
        }

        public ExportRequest(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }
}

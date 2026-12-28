package com.legacy.security.service;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

@Service
public class DocumentService {

    public List<String> listDocuments() {
        return Arrays.asList("architecture.pdf", "runbook.md");
    }

    @PreAuthorize("hasRole('ADMIN')")
    public String exportDocument(String documentName) {
        return "exported:" + documentName;
    }
}

package com.spoilerguardian;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AboutController {
    private final String applicationName;

    AboutController(@Value("${spring.application.name}") String applicationName) {
        this.applicationName = applicationName;
    }

    @GetMapping("/api/about")
    AboutResponse about() {
        return new AboutResponse(applicationName);
    }

    record AboutResponse(String name) {}
}

package com.spoilerguardian.show;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

@Component
@ConditionalOnProperty(name = "catalog.import-demo", havingValue = "true")
class CatalogImport implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(CatalogImport.class);
    private final ShowService service;

    CatalogImport(ShowService service) {
        this.service = service;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (long id : new long[]{169, 31396}) {
            try {
                long localId = service.importShow(id);
                log.info("Imported TVmaze show {} as local show {}", id, localId);
            } catch (RestClientException | DataIntegrityViolationException ex) {
                log.warn("Skipped TVmaze show {} ({}). Retry the import later.", id, ex.getClass().getSimpleName());
            }
        }
    }
}

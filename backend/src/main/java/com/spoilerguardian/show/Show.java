package com.spoilerguardian.show;

import java.time.LocalDate;
import java.util.List;

record Show(long tvmazeId, String title, String summary, LocalDate premieredOn,
            String sourceUrl, List<String> genres) {}

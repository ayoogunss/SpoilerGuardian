package com.spoilerguardian.show;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

// TVmaze sends many more fields. Keep strict validation on our own API requests.
@JsonIgnoreProperties(ignoreUnknown = true)
record TvMazeShowResponse(long id, String name, String url, LocalDate premiered,
                          String summary, List<String> genres) {}

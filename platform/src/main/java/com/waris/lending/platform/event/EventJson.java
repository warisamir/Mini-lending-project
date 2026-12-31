package com.waris.lending.platform.event;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@RequiredArgsConstructor
public class EventJson {

    private final JsonMapper mapper;

    String write(Object event) {
        return mapper.writeValueAsString(event);
    }

    public <T> T read(String json, Class<T> type) {
        return mapper.readValue(json, type);
    }

}

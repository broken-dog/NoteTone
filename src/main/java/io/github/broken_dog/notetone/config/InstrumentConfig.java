package io.github.broken_dog.notetone.config;

import java.util.List;

public record InstrumentConfig(String name, List<String> blocks, float volume) {

    public InstrumentConfig {
        blocks = List.copyOf(blocks);
    }
}

package io.github.broken_dog.notetone.instrument;

import java.nio.file.Path;

public final class TestInstruments {

    private TestInstruments() {
    }

    public static Instrument instrument(String name, float volume, Path directory, int... availableNotes) {
        boolean[] available = new boolean[Instrument.NOTE_COUNT];
        for (int note : availableNotes) {
            available[note] = true;
        }
        return new Instrument(name, volume, directory, available);
    }
}

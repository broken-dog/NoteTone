package io.github.broken_dog.notetone.instrument;

import java.nio.file.Path;
import java.util.Locale;

/** 音色数据实体 */
public final class Instrument {

    public static final int NOTE_COUNT = 25;
    public static final int LOWEST_NOTE = 0;
    public static final int HIGHEST_NOTE = 24;

    private final String name;
    private final float volume;
    private final Path directory;
    private final boolean[] availableNotes;

    Instrument(String name, float volume, Path directory, boolean[] availableNotes) {
        this.name = name;
        this.volume = volume;
        this.directory = directory;
        this.availableNotes = availableNotes.clone();
    }

    public String name() {
        return name;
    }

    public float volume() {
        return volume;
    }

    public Path directory() {
        return directory;
    }

    public Path noteFile(int note) {
        return directory.resolve(fileName(note));
    }

    public boolean isNoteAvailable(int note) {
        return isValidNote(note) && availableNotes[note];
    }

    public int availableNoteCount() {
        int count = 0;
        for (boolean available : availableNotes) {
            if (available) {
                count++;
            }
        }
        return count;
    }

    public static boolean isValidNote(int note) {
        return note >= LOWEST_NOTE && note <= HIGHEST_NOTE;
    }

    public static String fileName(int note) {
        return String.format(Locale.ROOT, "%02d.ogg", note);
    }
}

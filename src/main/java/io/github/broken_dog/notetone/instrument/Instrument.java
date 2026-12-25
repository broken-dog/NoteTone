package io.github.broken_dog.notetone.instrument;

import java.nio.file.Path;
import java.util.Locale;

/** 音色数据实体 */
public final class Instrument {

    public static final int NOTE_COUNT = 25;
    public static final int LOWEST_NOTE = 0;
    public static final int HIGHEST_NOTE = 24;

    public static final String SOUND_NAMESPACE = "notetone";
    /** 播放自定义音效时使用的包络音量，sounds.json 条目音量 = 音色音量 / 该值。 */
    public static final float PLAYBACK_VOLUME = 3.0F;
    /** 与包络音量 3.0 配合后，最大衰减距离保持为 48 格，与原版音符盒一致。 */
    public static final int ATTENUATION_DISTANCE = 48;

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

    /** sounds.json 中声音事件的键名（该文件位于 notetone 命名空间内）。 */
    public String soundEventName(int note) {
        return name + "_" + note;
    }

    /** 播放声音时使用的完整声音事件 ID。 */
    public String soundEventKey(int note) {
        return SOUND_NAMESPACE + ":" + soundEventName(note);
    }

    /** sounds.json 条目里引用的音频路径（不含 .ogg 扩展名）。 */
    public String soundFileReference(int note) {
        return SOUND_NAMESPACE + ":" + name + "/" + String.format(Locale.ROOT, "%02d", note);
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

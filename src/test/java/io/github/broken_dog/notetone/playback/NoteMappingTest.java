package io.github.broken_dog.notetone.playback;

import io.github.broken_dog.notetone.instrument.Instrument;
import io.github.broken_dog.notetone.instrument.TestInstruments;
import org.bukkit.Note;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NoteMappingTest {

    @Test
    void mapsAllTwentyFiveSemitonesToTheirSampleIndices() {
        Instrument piano = TestInstruments.instrument("piano", 1.0F, Path.of("piano"),
                IntStream.rangeClosed(0, 24).toArray());

        // 从最低的 F# 逐半音上行，独立验证映射顺序和跨八度边界。
        Note note = Note.sharp(0, Note.Tone.F);
        for (int expected = 0; expected <= 24; expected++) {
            assertEquals(expected, NoteBlockListener.playableNoteIndex(piano, note));
            if (expected < 24) {
                note = note.sharped();
            }
        }
    }

    @Test
    void missingSampleFallsBackWithoutSubstitutingAnotherOctaveOrAdjacentNote() {
        Instrument piano = TestInstruments.instrument("piano", 1.0F, Path.of("piano"), 0, 11, 13, 24);

        assertEquals(0, NoteBlockListener.playableNoteIndex(piano, new Note(0)));
        assertEquals(11, NoteBlockListener.playableNoteIndex(piano, new Note(11)));
        assertEquals(-1, NoteBlockListener.playableNoteIndex(piano, Note.sharp(1, Note.Tone.F)));
        assertEquals(13, NoteBlockListener.playableNoteIndex(piano, new Note(13)));
        assertEquals(24, NoteBlockListener.playableNoteIndex(piano, new Note(24)));
    }
}

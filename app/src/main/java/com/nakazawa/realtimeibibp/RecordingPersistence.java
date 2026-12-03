package com.nakazawa.realtimeibibp;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

final class RecordingPersistence {
    @FunctionalInterface
    interface Write {
        void run() throws IOException;
    }

    @FunctionalInterface
    interface Metadata {
        String json() throws IOException;
    }

    static void writeDataFiles(Write... writes) throws IOException {
        IOException failure = null;
        for (Write write : writes) {
            try {
                write.run();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Write through a sibling temporary file and rename it into place, so a failure
     * part-way never leaves a truncated file that the PC could take as complete, and
     * never truncates an earlier valid autosave. The ".persist-" name keeps the temporary
     * file out of the PC's "{session_id}*.csv" listing.
     */
    static void write(File file, String contents) throws IOException {
        // A short name: the final name may already be near the 255-byte limit.
        File temporary = File.createTempFile(".persist-", ".tmp", file.getParentFile());
        try {
            try (FileWriter writer = new FileWriter(temporary)) {
                writer.write(contents);
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }
}

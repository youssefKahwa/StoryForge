package com.storyforge.orchestrator.media;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

/**
 * Waiting for an outside program (FFmpeg, Remotion/Chrome, Claude Code, Real-ESRGAN) so that cancelling a run stops
 * it: when the waiting thread is interrupted, the program and everything it started are killed.
 */
public final class Processes {

    /** Usually a moment; a laptop on battery needed more than 15 s (run 265). */
    private static final long KILL_WAIT_SECONDS = 60;

    private Processes() {
    }

    public static boolean waitFor(Process process, long timeout, TimeUnit unit) throws InterruptedException {
        try {
            return process.waitFor(timeout, unit);
        } catch (InterruptedException e) {
            kill(process);
            throw e;
        }
    }

    /**
     * The program and all its children (a browser's tabs, a compositor), and waits until they are gone: on Windows a
     * process that is still closing keeps its log file locked, which made a render's retry fail at once (run 231).
     */
    public static void kill(Process process) {
        List<ProcessHandle> tree = Stream.concat(process.descendants(), Stream.of(process.toHandle())).toList();
        tree.forEach(ProcessHandle::destroyForcibly);
        try {
            CompletableFuture.allOf(tree.stream().map(ProcessHandle::onExit).toArray(CompletableFuture[]::new))
                    .get(KILL_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            // Killed anyway; whoever needs its files will see the real error.
        }
    }
}

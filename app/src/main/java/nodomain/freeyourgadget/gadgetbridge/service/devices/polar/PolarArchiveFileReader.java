/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.polar;

import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

import nodomain.freeyourgadget.gadgetbridge.proto.polar.PolarPftpProto;

/**
 * Serves the files of a {@code SYNCALL.TGZ} archive to {@link PolarHealthSync}, the way the watch
 * answers them over PFTP: a file as its bytes, a directory ({@code …/}) as a
 * {@code PbPFtpDirectory} listing of what the archive holds under it, anything absent as null.
 *
 * <p>Answers are posted to {@code executor}, never given inside {@link #get}. The health sync
 * counts the reads it is waiting for, and an answer arriving before the next read is asked would
 * let that count reach zero early and store twice. A single-threaded executor also keeps the
 * answers in the order they were asked, which the health sync relies on.
 */
public class PolarArchiveFileReader implements PolarHealthSync.FileReader {
    private static final Logger LOG = LoggerFactory.getLogger(PolarArchiveFileReader.class);

    /** Archive paths, without the leading slash: {@code U/0/20261126/ACT/ASAMPL0.BPB} */
    private final Map<String, byte[]> files;
    private final Executor executor;
    private final Runnable onFailure;

    /**
     * @param onFailure runs if handling an answer throws something the health sync does not catch
     *                  (an {@link Error}): it then never finishes, so the caller must end the sync
     */
    public PolarArchiveFileReader(final Map<String, byte[]> files, final Executor executor,
                                  final Runnable onFailure) {
        this.files = files;
        this.executor = executor;
        this.onFailure = onFailure;
    }

    @Override
    public void get(final String path, final BiConsumer<String, byte[]> callback) {
        executor.execute(() -> {
            try {
                callback.accept(path, read(path));
            } catch (final Throwable t) {
                LOG.error("Reading {} from the archive failed", path, t);
                onFailure.run();
            }
        });
    }

    @Nullable
    private byte[] read(final String path) {
        final String name = path.startsWith("/") ? path.substring(1) : path;
        if (!name.endsWith("/")) {
            return files.get(name);
        }
        // The direct children of the directory, sub-directories named with their trailing slash
        final Map<String, Long> children = new TreeMap<>();
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            if (!file.getKey().startsWith(name)) {
                continue;
            }
            final String rest = file.getKey().substring(name.length());
            final int slash = rest.indexOf('/');
            if (slash < 0) {
                children.put(rest, (long) file.getValue().length);
            } else {
                children.putIfAbsent(rest.substring(0, slash + 1), 0L);
            }
        }
        if (children.isEmpty()) {
            return null;
        }
        final PolarPftpProto.PbPFtpDirectory.Builder directory = PolarPftpProto.PbPFtpDirectory.newBuilder();
        for (final Map.Entry<String, Long> child : children.entrySet()) {
            directory.addEntries(PolarPftpProto.PbPFtpEntry.newBuilder()
                    .setName(child.getKey())
                    .setSize(child.getValue()));
        }
        return directory.build().toByteArray();
    }
}

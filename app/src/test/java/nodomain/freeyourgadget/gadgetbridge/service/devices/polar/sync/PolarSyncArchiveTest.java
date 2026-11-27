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
package nodomain.freeyourgadget.gadgetbridge.service.devices.polar.sync;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class PolarSyncArchiveTest {
    /**
     * What the watch is told it may delete, from an archive shaped like a real SYNCALL whose newest
     * day, 20260919, is the one being written. This is the code that deletes data on the watch.
     */
    @Test
    public void consumedPaths() throws Exception {
        final byte[] archive = new PolarSyncArchive()
                .add("SYNCOUT/20260918215500-AAAA-00000007-00.BPB", new byte[]{1})
                .add("U/0/AUTOS/AUTOS007.BPB", new byte[]{2})
                .add("U/0/AUTOS/AUTOS084.BPB", new byte[]{3})
                .add("U/0/AUTOS/AUTOSTMP.BPB", new byte[]{4})
                .addDirectory("U/0/20260915/")
                .addDirectory("U/0/20260915/ACT/")
                .add("U/0/20260917/ACT/ASAMPL0.BPB", new byte[]{5})
                .add("U/0/20260917/DSUM/DSUM.BPB", new byte[]{6})
                .add("U/0/20260917/E/093000/TSESS.BPB", new byte[]{7})
                .add("U/0/20260918/ACT/ASAMPL0.BPB", new byte[]{8})
                .add("U/0/20260919/ACT/ASAMPL0.BPB", new byte[]{9})
                .add("U/0/USERID.BPB", new byte[]{10})
                .add("U/0/S/UDEVSET.BPB", new byte[]{11})
                .add("U/0/ROUTES/0/PROUTE2.BPB", new byte[]{12})
                .add("U/0/FAV/00/ID.BPB", new byte[]{13})
                .build();

        assertEquals(Arrays.asList(
                "/SYNCOUT/20260918215500-AAAA-00000007-00.BPB",
                "/U/0/AUTOS/AUTOS007.BPB",
                "/U/0/AUTOS/AUTOS084.BPB",
                "/U/0/20260917/ACT/ASAMPL0.BPB",
                "/U/0/20260917/DSUM/DSUM.BPB",
                "/U/0/20260917/E/093000/TSESS.BPB",
                "/U/0/20260915/"
        ), PolarSyncArchive.consumedPaths(archive, "20260919", false));

        assertEquals(Arrays.asList(
                "/SYNCOUT/20260918215500-AAAA-00000007-00.BPB",
                "/U/0/AUTOS/AUTOS007.BPB",
                "/U/0/AUTOS/AUTOS084.BPB",
                "/U/0/20260917/ACT/ASAMPL0.BPB",
                "/U/0/20260917/DSUM/DSUM.BPB",
                "/U/0/20260915/"
        ), PolarSyncArchive.consumedPaths(archive, "20260919", true));

        assertEquals(PolarSyncArchive.consumedPaths(archive, "20260919", false),
                PolarSyncArchive.consumedPaths(archive, "20260921", false));
    }
}

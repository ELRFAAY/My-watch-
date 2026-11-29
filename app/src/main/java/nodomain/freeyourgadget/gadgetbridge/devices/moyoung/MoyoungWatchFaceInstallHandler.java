/*  Copyright (C) 2026 My Watch contributors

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
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.install.FwAppInstallerActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.install.InstallActivity;
import nodomain.freeyourgadget.gadgetbridge.devices.InstallHandler;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.GenericItem;
import nodomain.freeyourgadget.gadgetbridge.util.UriHelper;

/**
 * Installs a Moyoung / Da Fit binary watch face (.bin) on the watch.
 * <p>
 * The file layout follows the community tool dawft (david47k/dawft): a 1900 byte header
 * (fileID, dataCount, blobCount, faceNumber, then 10 byte "face data" entries) followed by the
 * image blobs. Only the header is read here, to show the user what is about to be sent.
 */
public class MoyoungWatchFaceInstallHandler implements InstallHandler {
    private static final Logger LOG = LoggerFactory.getLogger(MoyoungWatchFaceInstallHandler.class);

    public static final int MAX_FILE_SIZE = 2 * 1024 * 1024;

    private static final int HEADER_SIZE = 1900;
    private static final int FACE_DATA_OFFSET = 5;
    private static final int FACE_DATA_SIZE = 10;
    private static final int MAX_DATA_OBJECTS = 39;
    private static final int MAX_BLOBS = 250;
    private static final int DATA_TYPE_BACKGROUND = 0x01;

    private final Context context;

    private boolean valid = false;
    private int fileSize = 0;
    private int faceNumber = 0;
    private int width = -1;
    private int height = -1;

    public MoyoungWatchFaceInstallHandler(final Uri uri, final Context context) {
        this.context = context;
        try {
            parseHeader(readFile(uri, context));
        } catch (final Exception e) {
            LOG.error("Unable to read the watch face file", e);
            valid = false;
        }
    }

    /**
     * Reads the whole file behind the uri, refusing anything bigger than {@link #MAX_FILE_SIZE}.
     */
    @NonNull
    public static byte[] readFile(final Uri uri, final Context context) throws IOException {
        final UriHelper helper = UriHelper.get(uri, context);
        try (InputStream in = helper.openInputStream()) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > MAX_FILE_SIZE) {
                    throw new IOException("Watch face file is too large");
                }
            }
            return out.toByteArray();
        }
    }

    private void parseHeader(final byte[] data) {
        fileSize = data.length;
        if (data.length <= HEADER_SIZE) {
            return;
        }

        final int fileId = data[0] & 0xFF;
        if (fileId != 0x81 && fileId != 0x84 && fileId != 0x04) {
            LOG.warn("Unknown watch face fileID: 0x{}", Integer.toHexString(fileId));
            return;
        }

        final int dataCount = data[1] & 0xFF;
        final int blobCount = data[2] & 0xFF;
        if (dataCount > MAX_DATA_OBJECTS || blobCount == 0 || blobCount > MAX_BLOBS) {
            return;
        }

        final ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        faceNumber = buf.getShort(3) & 0xFFFF;

        // Type A faces (fileID 0x04) have a different, shorter entry layout: size is not read for them
        if (fileId != 0x04) {
            for (int i = 0; i < dataCount; i++) {
                final int offset = FACE_DATA_OFFSET + i * FACE_DATA_SIZE;
                if ((data[offset] & 0xFF) == DATA_TYPE_BACKGROUND) {
                    width = buf.getShort(offset + 6) & 0xFFFF;
                    height = buf.getShort(offset + 8) & 0xFFFF;
                    break;
                }
            }
        }

        valid = true;
    }

    @NonNull
    @Override
    public Class<? extends Activity> getInstallActivity() {
        return FwAppInstallerActivity.class;
    }

    @Override
    public boolean isValid() {
        return valid;
    }

    @Override
    public void validateInstallation(@NonNull final InstallActivity installActivity, @NonNull final GBDevice device) {
        installActivity.setInstallEnabled(false);

        if (!device.isConnected() || !(device.getDeviceCoordinator() instanceof AbstractMoyoungDeviceCoordinator)) {
            installActivity.setInfoText(context.getString(R.string.moyoung_watchface_install_not_supported));
            return;
        }

        if (device.isBusy()) {
            installActivity.setInfoText(device.getBusyTask());
            return;
        }

        final String sizeKb = (fileSize / 1024) + " KB";
        final GenericItem installItem = new GenericItem();
        installItem.setIcon(R.drawable.ic_firmware);
        installItem.setName(context.getString(R.string.moyoung_watchface_install_name, faceNumber));
        installItem.setDetails(width > 0 && height > 0 ? (width + "x" + height + ", " + sizeKb) : sizeKb);

        installActivity.setInfoText(context.getString(R.string.moyoung_watchface_install_warning));
        installActivity.setInstallItem(installItem);
        installActivity.setInstallEnabled(true);
    }

    @Override
    public void onStartInstall(@NonNull final GBDevice device) {
    }
}

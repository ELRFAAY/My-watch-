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
package nodomain.freeyourgadget.gadgetbridge.service.devices.huawei;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;

/**
 * Package name used on the watch for alarm calls ({@link nodomain.freeyourgadget.gadgetbridge.service.AlarmCallManager}).
 * <p>
 * The GT 4 only shows the caller text on its VoIP call screen for apps on a list in its firmware (WhatsApp and
 * Skype work; Line and unknown packages don't). For any other package it shows "answer on your phone", or the
 * caller and icon of the last known VoIP call. So alarm calls go to the watch as Skype (discontinued in 2025, so it
 * won't clash with real calls) by default; the user can pick WhatsApp, or the real source app, instead
 * ({@link #PREF_WATCH_APP}). The call screen shows the watch's built-in icon of that app (and "NA" as the name for
 * Skype); neither can be changed from the phone (an icon uploaded for the package is ignored there). See backlog T-022.
 */
public final class HuaweiAlarmCallPackage {
    public static final String PREF_WATCH_APP = "alarm_call_watch_app";
    public static final String SKYPE = "com.skype.raider";
    /// {@link #PREF_WATCH_APP} value: keep the alarm's real source package
    static final String WATCH_APP_SOURCE = "source";

    private HuaweiAlarmCallPackage() {
    }

    /**
     * Rewrite an alarm call so the watch shows it with the caller text.
     *
     * @param watchApp the {@link #PREF_WATCH_APP} value
     * @return the alarm's real source package (null if it had none)
     */
    @Nullable
    public static String apply(@NonNull final CallSpec callSpec, @Nullable final String watchApp) {
        final String source = callSpec.getSourceAppId();
        final String watchPackage = watchApp == null || watchApp.isEmpty() ? SKYPE : watchApp;
        if (WATCH_APP_SOURCE.equals(watchPackage)) {
            return source;
        }
        callSpec.setSourceAppId(watchPackage);
        final String key = callSpec.getKey();
        if (key != null && source != null) {
            callSpec.setKey(key.replace("|" + source + "|", "|" + watchPackage + "|"));
        }
        return source;
    }
}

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
package com.eveningoutpost.dexdrip.services.broadcastservice.models;

import android.os.Parcel;
import android.os.Parcelable;

import androidx.annotation.Keep;

/**
 * Client settings for the xDrip+ "Broadcast Service" API (also implemented by Juggluco).
 * The package, class name and parcel layout must match what xDrip+ and Juggluco expect, because
 * the receiving app unparcels it by class name.
 */
@Keep
public class Settings implements Parcelable {
    public static final Creator<Settings> CREATOR = new Creator<>() {
        @Override
        public Settings createFromParcel(final Parcel in) {
            return new Settings(in);
        }

        @Override
        public Settings[] newArray(final int size) {
            return new Settings[size];
        }
    };

    private String apkName;
    private long graphStart;
    private long graphEnd;
    private boolean displayGraph;

    public Settings(final String apkName, final long graphStart, final long graphEnd, final boolean displayGraph) {
        this.apkName = apkName;
        this.graphStart = graphStart;
        this.graphEnd = graphEnd;
        this.displayGraph = displayGraph;
    }

    protected Settings(final Parcel in) {
        apkName = in.readString();
        graphStart = in.readLong();
        graphEnd = in.readLong();
        displayGraph = in.readInt() == 1;
    }

    @Override
    public void writeToParcel(final Parcel dest, final int flags) {
        dest.writeString(apkName);
        dest.writeLong(graphStart);
        dest.writeLong(graphEnd);
        dest.writeInt(displayGraph ? 1 : 0);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public String getApkName() {
        return apkName;
    }

    public long getGraphStart() {
        return graphStart;
    }

    public long getGraphEnd() {
        return graphEnd;
    }

    public boolean isDisplayGraph() {
        return displayGraph;
    }
}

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

/** A point of a graph line sent by xDrip+/Juggluco (x = time / fuzzer, y = glucose). */
@Keep
public class GraphPoint implements Parcelable {
    public static final Creator<GraphPoint> CREATOR = new Creator<>() {
        @Override
        public GraphPoint createFromParcel(final Parcel in) {
            return new GraphPoint(in);
        }

        @Override
        public GraphPoint[] newArray(final int size) {
            return new GraphPoint[size];
        }
    };

    public float x;
    public float y;

    public GraphPoint(final float x, final float y) {
        this.x = x;
        this.y = y;
    }

    protected GraphPoint(final Parcel in) {
        x = in.readFloat();
        y = in.readFloat();
    }

    @Override
    public void writeToParcel(final Parcel dest, final int flags) {
        dest.writeFloat(x);
        dest.writeFloat(y);
    }

    @Override
    public int describeContents() {
        return 0;
    }
}

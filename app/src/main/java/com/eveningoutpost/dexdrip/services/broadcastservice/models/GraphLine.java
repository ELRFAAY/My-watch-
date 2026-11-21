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

import java.util.ArrayList;
import java.util.List;

/**
 * A graph line sent by xDrip+/Juggluco in BG updates. Must exist with this exact name, or the
 * whole extras bundle of an update with a graph can't be read.
 */
@Keep
public class GraphLine implements Parcelable {
    public static final Creator<GraphLine> CREATOR = new Creator<>() {
        @Override
        public GraphLine createFromParcel(final Parcel in) {
            return new GraphLine(in);
        }

        @Override
        public GraphLine[] newArray(final int size) {
            return new GraphLine[size];
        }
    };

    public List<GraphPoint> values;
    private int color;

    public GraphLine(final int color) {
        this.values = new ArrayList<>();
        this.color = color;
    }

    @SuppressWarnings({"unchecked", "deprecation"})
    protected GraphLine(final Parcel in) {
        values = in.readArrayList(GraphPoint.class.getClassLoader());
        color = in.readInt();
    }

    @Override
    public void writeToParcel(final Parcel dest, final int flags) {
        dest.writeList(values);
        dest.writeInt(color);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public int getColor() {
        return color;
    }
}

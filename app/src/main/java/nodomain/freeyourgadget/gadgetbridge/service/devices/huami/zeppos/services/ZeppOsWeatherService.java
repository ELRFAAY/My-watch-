/*  Copyright (C) 2025 José Rebelo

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
package nodomain.freeyourgadget.gadgetbridge.service.devices.huami.zeppos.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.model.WeatherSpec;
import nodomain.freeyourgadget.gadgetbridge.model.weather.Weather;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huami.zeppos.AbstractZeppOsService;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huami.zeppos.ZeppOsSupport;

public class ZeppOsWeatherService extends AbstractZeppOsService {
    private static final Logger LOG = LoggerFactory.getLogger(ZeppOsWeatherService.class);

    private static final short ENDPOINT = 0x000e;

    private static final byte CMD_SET_CURRENT_LOCATION = 0x07;
    private static final byte CMD_SET_DEFAULT_LOCATION = 0x09;
    private static final byte CMD_DEFAULT_LOCATION_ACK = 0x0a;

    public ZeppOsWeatherService(final ZeppOsSupport support) {
        super(support, false);
    }

    @Override
    public short getEndpoint() {
        return ENDPOINT;
    }

    @Override
    public void handlePayload(final byte[] payload) {
        LOG.info("Weather payload: {}", toHex(payload));
        //noinspection SwitchStatementWithTooFewBranches
        switch (payload[0]) {
            case CMD_DEFAULT_LOCATION_ACK:
                LOG.info("Weather default location ACK, status = {}", payload[1]);
                return;
            default:
                LOG.warn("Unexpected weather byte {}", String.format("0x%02x", payload[0]));
        }
    }

    private static String toHex(final byte[] data) {
        final StringBuilder sb = new StringBuilder(data.length * 3);
        for (final byte b : data) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    public void onSendWeather() {
        final WeatherSpec weatherSpec = Weather.getWeatherSpec();
        if (weatherSpec == null) {
            LOG.warn("No weather found in singleton");
            return;
        }

        // Weather is not sent directly to the bands, they send HTTP requests for each location.
        // When we have a weather update, set the default location to that location on the band.
        // TODO: Support for multiple weather locations

        float lat = weatherSpec.getLatitude();
        float lon = weatherSpec.getLongitude();
        if (lat == 0f && lon == 0f) {
            // Some weather providers don't populate WeatherSpec coords on broadcast.
            // Fall back to user-configured location pref so the watch gets a valid
            // default location and accepts subsequent v5 HTTP responses (issue #5653).
            lat = GBApplication.getPrefs().getFloat("location_latitude", 0f);
            lon = GBApplication.getPrefs().getFloat("location_longitude", 0f);
        }
        final long locationKeyId = weatherSpec.getTimestamp() & 0xFFFFFFFFL;
        final String locationKey = String.format(Locale.ROOT, "%.4f,%.4f,xiaomi_accu:%d", lat, lon, locationKeyId);
        final String locationName = Objects.requireNonNullElse(weatherSpec.getLocation(), "Unknown");

        try {
            final byte[] keyBytes = locationKey.getBytes(StandardCharsets.UTF_8);
            final byte[] nameBytes = locationName.getBytes(StandardCharsets.UTF_8);

            // Zepp sends the current location first, then the default location. GB used to
            // send only the default command with type 0x02, which the watch acknowledged but
            // did not use to refresh the weather. Replicate the observed Zepp sequence.
            final ByteArrayOutputStream currentLocation = new ByteArrayOutputStream();
            currentLocation.write(CMD_SET_CURRENT_LOCATION);
            currentLocation.write(keyBytes);
            currentLocation.write((byte) 0x00);
            currentLocation.write(nameBytes);
            currentLocation.write((byte) 0x00);
            currentLocation.write((byte) 0x01);
            write("set current weather location", currentLocation.toByteArray());

            final ByteArrayOutputStream defaultLocation = new ByteArrayOutputStream();
            defaultLocation.write(CMD_SET_DEFAULT_LOCATION);
            defaultLocation.write((byte) 0x04); // 4 for default, 2 for current
            defaultLocation.write((byte) 0x00);
            defaultLocation.write((byte) 0x00);
            defaultLocation.write((byte) 0x00);
            defaultLocation.write(keyBytes);
            defaultLocation.write((byte) 0x00);
            defaultLocation.write(nameBytes);
            defaultLocation.write((byte) 0x00);
            write("set default weather location", defaultLocation.toByteArray());
        } catch (final Exception e) {
            LOG.error("Failed to set weather location", e);
        }
    }
}

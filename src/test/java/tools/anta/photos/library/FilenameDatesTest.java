package tools.anta.photos.library;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FilenameDatesTest {
    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "1577836800000.png,                     2020-01-01T00:00",
        "1577836800000123.jpg,                  2020-01-01T00:00",
        "1577836800000 (2).png,                 2020-01-01T00:00",
        "user-1212092628029698048-img1.jpg,     2019-12-31T19:26:16.771",
        "IMG_20210405_101530.jpg,               2021-04-05T10:15:30",
        "PXL_20210405_101530123.jpg,            2021-04-05T10:15:30",
        "Screenshot 2022-03-01 at 09.08.07.png, 2022-03-01T09:08:07",
        "2022-03-01.png,                        2022-03-01T00:00",
        "20210230.png,                          none",
        "20990101.png,                          none",
        "9999999999999.png,                     none",
        "holiday.png,                           none",
        "12345678.png,                          none",
    })
    void find(String name, String expected) {
        var found = FilenameDates.find(name, Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        assertEquals(expected, found.map(Object::toString).orElse(null));
    }
}

package com.nbaencyclopedia.identity.config;

import java.util.UUID;

import com.fasterxml.uuid.Generators;
import com.fasterxml.uuid.impl.TimeBasedEpochGenerator;

/**
 * UUIDv7 ids: the first 48 bits are a timestamp, so new ids sort after old ones and
 * MySQL inserts stay at the end of the index. They are created in Java, before the
 * insert, so the same id can go into the row and into the event in one transaction.
 */
public final class Ids {

    private static final TimeBasedEpochGenerator GENERATOR = Generators.timeBasedEpochGenerator();

    private Ids() {}

    public static UUID newId() {
        return GENERATOR.generate();
    }
}

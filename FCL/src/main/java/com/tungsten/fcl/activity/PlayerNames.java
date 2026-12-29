package com.tungsten.fcl.activity;

import java.util.concurrent.ThreadLocalRandom;

final class PlayerNames {
    private static final String[] FIRST = {
        "Sunny", "Little", "Misty", "Maple", "Star", "Lucky", "Snow", "Honey",
        "Cloud", "Berry", "Mochi", "Moon", "Peach", "Mint", "Coco", "Blue"
    };
    private static final String[] LAST = {
        "Fox", "Bunny", "Panda", "Cat", "Bear", "Owl", "Finch", "Otter",
        "Puff", "Koala", "Wolf", "Lynx", "Fawn", "Cub", "Duck", "Penguin"
    };

    static String next(String previous) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        String name;
        do {
            name = FIRST[rng.nextInt(FIRST.length)] + LAST[rng.nextInt(LAST.length)] + rng.nextInt(100, 1000);
        } while (name.equalsIgnoreCase(previous));
        return name;
    }
}

package io.jingproject.net;

public sealed interface NetOption {
    record BoolOption(boolean value) implements NetOption {

    }

    record IntOption(int value) implements NetOption {

    }

    record LongOption(long value) implements NetOption {

    }

    record StrOption(String value) implements NetOption {

    }
}

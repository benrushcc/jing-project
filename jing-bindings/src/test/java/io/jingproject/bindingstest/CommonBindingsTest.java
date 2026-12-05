package io.jingproject.bindingstest;

import io.jingproject.bindings.CommonBindings;
import io.jingproject.common.Utils;
import io.jingproject.ffm.Libs;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Objects;

public class CommonBindingsTest {
    private static final CommonBindings COMMON_BINDING = Objects.requireNonNull(Libs.impl(CommonBindings.class), "cannot initialize common bindings");

    @Test
    public void versionTest() {
        Assertions.assertEquals(COMMON_BINDING.majorVersion(), Utils.majorVersion());
        Assertions.assertEquals(COMMON_BINDING.minorVersion(), Utils.minorVersion());
        Assertions.assertEquals(COMMON_BINDING.patchVersion(), Utils.patchVersion());
        Assertions.assertEquals(COMMON_BINDING.versionString(), Utils.versionString());
    }
}

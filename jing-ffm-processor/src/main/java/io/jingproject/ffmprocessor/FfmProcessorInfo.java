package io.jingproject.ffmprocessor;

import io.jingproject.common.Os;

import javax.lang.model.element.TypeElement;
import java.util.List;

public record FfmProcessorInfo(
        TypeElement element,
        String libName,
        List<String> dependsOn,
        List<Os> supportedOS,
        String onLoad,
        List<FfmDowncallInfo> ffmDowncallInfos
) {
}

package io.jingproject.ffm;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record LibDescriptor (
        String libName,
        String mappedName,
        Path libPath,
        List<Path> depPaths,
        SymbolLookup libLookup,
        List<SymbolLookup> depLookups,
        String onload,
        Map<String, MemorySegment> methods,
        Object impl
) {
}

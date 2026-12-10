package io.jingproject.ffm;

import io.jingproject.common.anno.ProcessorApi;

import java.io.File;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

// Libs is a unified entry for managing dynamic library loading,
// providing a standardized implementation across different operating systems.
// the search path is first checked using the property specified by '-D'
// as jing.library.path.
// then, it looks for directories specified by the JING_LIBRARY_PATH
// environment variable.
// finally, it searches the default directories specified by java.library.path,
// which is the default loadLibrary() behavior of the JDK.
// if a library or function is not found, the program can still start normally
// as long as the invalid methods are not invoked.
@ProcessorApi
public final class Libs {

    // all the dynamic library search directories ordered by priority
    private static final List<String> SEARCH_PATH = createSearchPath();

    // critical path could be disabled globally to ensure safepoint is always checked on each downcall.
    // enabling critical is strongly recommended, the improvement is significant for very short calls.
    // only disable it when problems caused by critical calls are actually encountered,
    // to trade a little performance for stability.
    private static final boolean JING_CRITICAL = Boolean.parseBoolean(System.getProperty("jing.ffm.critical", "true"));
    private static final Map<Class<?>, LibDescriptor> LIB_MAPPINGS;

    static {
        try {
            List<LibFacade> facades = ServiceLoader.load(LibFacade.class).stream().map(ServiceLoader.Provider::get).toList();
            Map<Class<?>, LibDescriptor> libMappings = new HashMap<>();
            for (LibFacade facade : facades) {
                libMappings.put(facade.target(), buildLibDescriptor(facade));
            }
            LIB_MAPPINGS = Map.copyOf(libMappings);
        } catch (Throwable t) {
            throw new ExceptionInInitializerError(t);
        }
    }

    private Libs() {
        throw new UnsupportedOperationException("utility class");
    }

    private static LibDescriptor buildLibDescriptor(LibFacade facade) throws Throwable {
        List<Path> depPaths = new ArrayList<>();
        for (String depName : facade.dependsOn()) {
            String depMappedName = System.mapLibraryName(depName);
            depPaths.add(Objects.requireNonNull(searchLibrary(depMappedName), "library not found: " + depMappedName));
        }
        List<SymbolLookup> depLookups = new ArrayList<>();
        for (Path depPath : depPaths) {
            depLookups.add(SymbolLookup.libraryLookup(depPath, Arena.global()));
        }
        String libName = facade.libName();
        String mappedName = System.mapLibraryName(libName);
        Path libPath = Objects.requireNonNull(searchLibrary(mappedName), "library not found: " + mappedName);
        SymbolLookup libLookup = SymbolLookup.libraryLookup(libPath, Arena.global());
        String onLoad = facade.onLoad();
        if(!onLoad.isBlank()) {
            MemorySegment m = libLookup.find(onLoad).orElseThrow();
            int r = (int) Linker.nativeLinker().downcallHandle(m, FunctionDescriptor.of(ValueLayout.JAVA_INT)).invokeExact();
            if(r != 0) {
                throw new ForeignException("failed to initialize target library : " + libName + " , onLoad method return value : " + r);
            }
        }
        Map<String, MemorySegment> functions = new HashMap<>();
        for (String methodName : facade.methodNames()) {
            functions.put(methodName, libLookup.find(methodName).orElse(MemorySegment.NULL));
        }
        return new LibDescriptor(libName, mappedName, libPath, List.copyOf(depPaths), libLookup, List.copyOf(depLookups), onLoad, Map.copyOf(functions), facade.impl());
    }

    // library search paths ordered by priority, from most specific to least:
    //   1. the 'jing.library.path' system property (-Djing.library.path),
    //      an explicit per-process override.
    //   2. the JING_LIBRARY_PATH environment variable, a machine-wide fallback.
    //   3. java.library.path, the jvm default search path.
    // only existing directories are collected, so the caller (searchLibrary)
    // can simply probe each path in order and stop at the first hit.
    private static List<String> createSearchPath() {
        List<String> r = new ArrayList<>();
        String argPath = System.getProperty("jing.library.path");
        if (argPath != null && !argPath.isBlank() && Files.isDirectory(Paths.get(argPath))) {
            r.add(argPath);
        }
        String envPath = System.getenv("JING_LIBRARY_PATH");
        if (envPath != null && !envPath.isBlank() && Files.isDirectory(Paths.get(envPath))) {
            r.add(envPath);
        }
        for (String p : System.getProperty("java.library.path", "").split(File.pathSeparator)) {
            if (!p.isBlank() && Files.isDirectory(Paths.get(p))) {
                r.add(p);
            }
        }
        return List.copyOf(r);
    }

    // returns the first searched path for the given library name after mapping,
    // or {@code null} if not found.
    private static Path searchLibrary(String mappedLibraryName) {
        for (String searchPath : SEARCH_PATH) {
            Path p = Paths.get(searchPath, mappedLibraryName);
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }

    public static MemorySegment addr(Class<?> libType, String methodName) {
        LibDescriptor libDescriptor = LIB_MAPPINGS.get(libType);
        if (libDescriptor == null) {
            return MemorySegment.NULL;
        }
        MemorySegment segment = libDescriptor.methods().get(methodName);
        if (segment == null) {
            return MemorySegment.NULL;
        }
        return segment;
    }

    public static MethodHandle mh(Class<?> libType, String methodName, Class<?> returnType, List<Class<?>> parameterTypes, boolean critical) {
        MemorySegment addr = addr(libType, methodName);
        if(addr.address() == 0L) {
            MethodHandle mh = MethodHandles.throwException(returnType, ForeignException.class)
                    .bindTo(new ForeignException("native method not found : " + methodName));
            if (!parameterTypes.isEmpty()) {
                mh = MethodHandles.dropArguments(mh, 0, parameterTypes);
            }
            return mh;
        }
        FunctionDescriptor descriptor;
        if(parameterTypes.isEmpty()) {
            descriptor = returnType == void.class ? FunctionDescriptor.ofVoid() : FunctionDescriptor.of(castMemoryLayout(returnType));
        } else {
            MemoryLayout[] layouts = new MemoryLayout[parameterTypes.size()];
            for (int i = 0; i < parameterTypes.size(); i++) {
                layouts[i] = castMemoryLayout(parameterTypes.get(i));
            }
            descriptor = returnType == void.class ? FunctionDescriptor.ofVoid(layouts) : FunctionDescriptor.of(castMemoryLayout(returnType), layouts);
        }
        Linker linker = Linker.nativeLinker();
        return (JING_CRITICAL && critical) ?
                linker.downcallHandle(addr, descriptor, Linker.Option.critical(false)) :
                linker.downcallHandle(addr, descriptor);
    }

    private static MemoryLayout castMemoryLayout(Class<?> type) {
        if (type == byte.class) {
            return ValueLayout.JAVA_BYTE;
        }
        if (type == boolean.class) {
            return ValueLayout.JAVA_BOOLEAN;
        }
        if (type == short.class) {
            return ValueLayout.JAVA_SHORT;
        }
        if (type == char.class) {
            return ValueLayout.JAVA_CHAR;
        }
        if (type == int.class) {
            return ValueLayout.JAVA_INT;
        }
        if (type == long.class) {
            return ValueLayout.JAVA_LONG;
        }
        if (type == float.class) {
            return ValueLayout.JAVA_FLOAT;
        }
        if (type == double.class) {
            return ValueLayout.JAVA_DOUBLE;
        }
        if (type == MemorySegment.class) {
            return ValueLayout.ADDRESS;
        }
        throw new ForeignException("unknown type : " + type);
    }

    // find the target libDescriptor by the given type.
    // returns the library descriptor for the given type, or {@code null}
    // if the library is missing or unsupported on the current operating system.
    // for optimal performance, callers should store the return value
    // in a {@code static final} field.
    public static <T> LibDescriptor libDescriptor(Class<T> type) {
        return LIB_MAPPINGS.get(type);
    }

    // find the target impl by the given type.
    // returns the library impl for the given type, or {@code null}
    // if the library is missing or unsupported on the current operating system.
    // for optimal performance, callers should store the return value
    // in a {@code static final} field.
    @SuppressWarnings("unchecked")
    public static <T> T impl(Class<T> type) {
        LibDescriptor libDescriptor = libDescriptor(type);
        if(libDescriptor == null) {
            return null;
        }
        return (T) libDescriptor.impl();
    }

    // cold path for handling potential Throwables from MethodHandle invocation.
    // rethrows Error and RuntimeException as-is; wraps other Throwables.
    public static RuntimeException sanitize(Throwable t) {
        if(t instanceof Error err) {
            throw err;
        }
        if(t instanceof RuntimeException re) {
            return re;
        }
        return new UndeclaredThrowableException(t);
    }
}

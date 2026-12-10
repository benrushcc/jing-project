package io.jingproject.ffmprocessor;

import io.jingproject.common.Os;
import io.jingproject.common.anno.Generated;
import io.jingproject.common.anno.Provider;
import io.jingproject.commonprocess.AnnoUtil;
import io.jingproject.commonprocess.AnnotationProcessorException;
import io.jingproject.commonprocess.GeneratorBlock;
import io.jingproject.commonprocess.GeneratorSource;
import io.jingproject.ffm.Downcall;
import io.jingproject.ffm.FFM;
import io.jingproject.ffm.LibFacade;
import io.jingproject.ffm.Libs;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.*;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

public final class FfmProcessor extends AbstractProcessor {
    private static final Set<Modifier> SKIPPED_MODIFIERS = Set.of(Modifier.DEFAULT, Modifier.STATIC, Modifier.PRIVATE);
    private TypeMirror memorySegmentType;

    @Override
    public synchronized void init(ProcessingEnvironment processingEnv) {
        super.init(processingEnv);
        memorySegmentType = processingEnv.getElementUtils()
                .getTypeElement(MemorySegment.class.getCanonicalName()).asType();
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(FFM.class.getCanonicalName());
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        if (roundEnv.processingOver()) {
            return true;
        }
        for (Element e : roundEnv.getElementsAnnotatedWith(FFM.class)) {
            TypeElement t = AnnoUtil.castTypeElement(e);
            checkFfmElement(t);
            FfmProcessorInfo ffmProcessorInfo = createFfmInfo(t);
            GeneratorSource facadeSource = new GeneratorSource(ffmProcessorInfo.element(), "LibFacade");
            facadeSource.addBlock(headBlock(facadeSource));
            facadeSource.addBlock(constructorBlock(facadeSource));
            facadeSource.addBlock(targetMethodBlock(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(libNameMethodBlock(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(dependsOnMethodBlock(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(supportedOSMethodBlock(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(onLoadMethodBlock(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(methodNamesMethodBlock(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(implMethodBlock(facadeSource));
            facadeSource.addBlocks(implClassBlocks(facadeSource, ffmProcessorInfo));
            facadeSource.addBlock(new GeneratorBlock().unindent().addLine("}").newLine());
            facadeSource.writeToFiler(processingEnv);
        }
        return true;
    }

    private static void checkLibraryName(String libraryName) {
        if(libraryName.isBlank()) {
            throw new AnnotationProcessorException("ffm library name must not be empty");
        }
        for(int i = 0; i < libraryName.length(); i++) {
            char c = libraryName.charAt(i);
            if(c >= 'A' && c <= 'Z') {
                continue ;
            }
            if(c >= 'a' && c <= 'z') {
                continue ;
            }
            if(c >= '0' && c <= '9') {
                continue;
            }
            if(c == '_' || c == '-') {
                continue;
            }
            throw new AnnotationProcessorException("illegal library name : " + libraryName);
        }
    }

    private void checkFfmElement(TypeElement t) {
        // check registration capability
        AnnoUtil.checkTypeElementForRegister(t);
        // must be interface
        if (t.getKind() != ElementKind.INTERFACE) {
            throw new AnnotationProcessorException("only interface elements are supported by ffm bindings : " + t.getQualifiedName());
        }
        // must be non-sealed
        if (t.getModifiers().contains(Modifier.SEALED)) {
            throw new AnnotationProcessorException("only non-sealed interfaces are supported by ffm bindings : " + t.getQualifiedName());
        }
        // must not extend other interfaces
        if(!t.getInterfaces().isEmpty()) {
            throw new AnnotationProcessorException("only non-inherited interfaces are supported by ffm bindings : " + t.getQualifiedName());
        }
        // check ffm parameters
        FFM ffm = Objects.requireNonNull(t.getAnnotation(FFM.class));
        checkLibraryName(ffm.libraryName());
        for (String dependedLibraryName : ffm.dependsOn()) {
            checkLibraryName(dependedLibraryName);
        }
        if (ffm.supportedOS().length == 0) {
            throw new AnnotationProcessorException("ffm library must have supported operating system : " + t.getQualifiedName());
        }
        // check downcall parameters
        boolean noDowncall = true;
        for (Element el : t.getEnclosedElements()) {
            if (el.getKind() == ElementKind.METHOD) {
                ExecutableElement ex = AnnoUtil.castExecutableElement(el);
                if (!Collections.disjoint(ex.getModifiers(), SKIPPED_MODIFIERS)) {
                    continue;
                }
                // downcall annotation must not be null
                if (ex.getAnnotation(Downcall.class) == null) {
                    throw new AnnotationProcessorException("ffm method must be annotated with downcall information : " + ex.getSimpleName());
                }
                // downcall method must not be var-args
                if (ex.isVarArgs()) {
                    throw new AnnotationProcessorException("only non-varargs method can be annotated with downcall information : " + ex.getSimpleName());
                }
                // downcall method must not throw exceptions
                if (!ex.getThrownTypes().isEmpty()) {
                    throw new AnnotationProcessorException("only non-thrown method can be annotated with downcall information : " + ex.getSimpleName());
                }
                // downcall method cannot have type parameters
                if (!ex.getTypeParameters().isEmpty()) {
                    throw new AnnotationProcessorException("only non-type parameters method can be annotated with downcall information : " + ex.getSimpleName());
                }
                noDowncall = false;
            }
        }
        if (noDowncall) {
            throw new AnnotationProcessorException("downcall method not found in ffm bindings : " + t.getQualifiedName());
        }
    }

    private FfmProcessorInfo createFfmInfo(TypeElement typeElement) {
        FFM ffm = Objects.requireNonNull(typeElement.getAnnotation(FFM.class));
        List<FfmDowncallInfo> ffmDowncallInfos = new ArrayList<>();
        int index = 0;
        for (Element el : typeElement.getEnclosedElements()) {
            if (el.getKind() == ElementKind.METHOD) {
                ExecutableElement executableElement = AnnoUtil.castExecutableElement(el);
                if (!Collections.disjoint(executableElement.getModifiers(), SKIPPED_MODIFIERS)) {
                    continue;
                }
                Downcall dc = Objects.requireNonNull(executableElement.getAnnotation(Downcall.class));
                ffmDowncallInfos.add(new FfmDowncallInfo(index, executableElement, dc.methodName(), dc.critical()));
                index++; // no overflow
            }
        }
        return new FfmProcessorInfo(typeElement, ffm.libraryName(), List.of(ffm.dependsOn()), List.of(ffm.supportedOS()), ffm.onLoad(), List.copyOf(ffmDowncallInfos));
    }

    private GeneratorBlock headBlock(GeneratorSource facadeSource) {
        String providerClassName = facadeSource.register(Provider.class);
        String generatedClassName = facadeSource.register(Generated.class);
        String libFacadeClassName = facadeSource.register(LibFacade.class);
        String facadeClassName = facadeSource.className();
        String atomicBooleanClassName = facadeSource.register(AtomicBoolean.class);
        return new GeneratorBlock()
                .addLine("@" + providerClassName + "(target = " + libFacadeClassName + ".class)")
                .addLine("@" + generatedClassName)
                .addLine("public final class " + facadeClassName + " implements " + libFacadeClassName + " {")
                .indent()
                .addLine("private static final " + atomicBooleanClassName + " GUARD = new " + atomicBooleanClassName + "(false);")
                .addLine("private static final Impl IMPL = new Impl();")
                .newLine();
    }

    private GeneratorBlock constructorBlock(GeneratorSource facadeSource) {
        String illegalStateExceptionClassName = facadeSource.register(IllegalStateException.class);
        return new GeneratorBlock()
                .addLine("public " + facadeSource.className() + "() {")
                .indent()
                .addLine("if(!GUARD.compareAndSet(false, true)) {")
                .indent()
                .addLine("throw new " + illegalStateExceptionClassName + "();")
                .unindent()
                .addLine("}")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock targetMethodBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String overrideClassName = facadeSource.register(Override.class);
        String classClassName = facadeSource.register(Class.class);
        String targetClassName = facadeSource.register(ffmProcessorInfo.element());
        return new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + classClassName + "<?> target() {")
                .indent()
                .addLine("return " + targetClassName + ".class;")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock libNameMethodBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String overrideClassName = facadeSource.register(Override.class);
        String stringClassName = facadeSource.register(String.class);
        return new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + stringClassName + " libName() {")
                .indent()
                .addLine("return " + AnnoUtil.escapeStrLiteral(ffmProcessorInfo.libName()) + ";")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock dependsOnMethodBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String overrideClassName = facadeSource.register(Override.class);
        String listClassName = facadeSource.register(List.class);
        String stringClassName = facadeSource.register(String.class);
        GeneratorBlock b = new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + listClassName + "<" + stringClassName + "> dependsOn() {")
                .indent()
                .addLine("return " + listClassName + ".of(")
                .indent();
        List<String> values = ffmProcessorInfo.dependsOn();
        for (int i = 0; i < values.size(); i++) {
            String sep = i == values.size() - 1 ? "" : ",";
            b.addLine(AnnoUtil.escapeStrLiteral(values.get(i)) + sep);
        }
        return b.unindent()
                .addLine(");")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock supportedOSMethodBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String overrideClassName = facadeSource.register(Override.class);
        String listClassName = facadeSource.register(List.class);
        String osClassName = facadeSource.register(Os.class);
        String osListValue = ffmProcessorInfo.supportedOS()
                .stream()
                .map(o -> osClassName + "." + o.name())
                .collect(Collectors.joining(", "));
        return new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + listClassName + "<" + osClassName + "> supportedOS() {")
                .indent()
                .addLine("return " + listClassName + ".of(" + osListValue + ");")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock onLoadMethodBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String overrideClassName = facadeSource.register(Override.class);
        String stringClassName = facadeSource.register(String.class);
        return new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + stringClassName + " onLoad() {")
                .indent()
                .addLine("return " + AnnoUtil.escapeStrLiteral(ffmProcessorInfo.onLoad()) + ";")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock methodNamesMethodBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String overrideClassName = facadeSource.register(Override.class);
        String listClassName = facadeSource.register(List.class);
        String stringClassName = facadeSource.register(String.class);
        GeneratorBlock b = new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + listClassName + "<" + stringClassName + "> methodNames() {")
                .indent()
                .addLine("return " + listClassName + ".of(")
                .indent();
        List<FfmDowncallInfo> values = ffmProcessorInfo.ffmDowncallInfos();
        for (int i = 0; i < values.size(); i++) {
            String sep = i == values.size() - 1 ? "" : ",";
            b.addLine(AnnoUtil.escapeStrLiteral(values.get(i).methodName()) + sep);
        }
        return b.unindent()
                .addLine(");")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock implMethodBlock(GeneratorSource facadeSource) {
        String overrideClassName = facadeSource.register(Override.class);
        String objectClassName = facadeSource.register(Object.class);
        return new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + objectClassName + " impl() {")
                .indent()
                .addLine("return IMPL;")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private List<GeneratorBlock> implClassBlocks(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        List<GeneratorBlock> r = new ArrayList<>();
        r.add(implClassHeadBlock(facadeSource, ffmProcessorInfo));
        for (FfmDowncallInfo ffmDowncallInfo : ffmProcessorInfo.ffmDowncallInfos()) {
            r.add(downcallMethodBlock(facadeSource, ffmDowncallInfo));
        }
        r.add(new GeneratorBlock()
                .unindent()
                .addLine("}")
                .newLine());
        return r;
    }

    private GeneratorBlock implClassHeadBlock(GeneratorSource facadeSource, FfmProcessorInfo ffmProcessorInfo) {
        String targetClassName = facadeSource.register(ffmProcessorInfo.element());
        String listClassName = facadeSource.register(List.class);
        String methodHandleClassName = facadeSource.register(MethodHandle.class);
        String libsClassName = facadeSource.register(Libs.class);
        String indexOutOfBoundsExceptionClassName = facadeSource.register(IndexOutOfBoundsException.class);
        GeneratorBlock b = new GeneratorBlock()
                .addLine("private static final class Impl implements " + targetClassName + " {")
                .indent()
                .addLine("private static final " + listClassName + "<" + methodHandleClassName + "> MHS = "
                        + listClassName + ".ofLazy(" + ffmProcessorInfo.ffmDowncallInfos().size() + ", Impl::makeMHS);")
                .newLine()
                .addLine("private static " + methodHandleClassName + " makeMHS(int index) {")
                .indent()
                .addLine("return switch (index) {")
                .indent();
        for (FfmDowncallInfo ffmDowncallInfo : ffmProcessorInfo.ffmDowncallInfos()) {
            ExecutableElement executableElement = ffmDowncallInfo.element();
            String returnType = castFfmReturnType(facadeSource, executableElement.getReturnType()) + ".class";
            String parameters = executableElement.getParameters().stream()
                    .map(v -> castFfmParameterType(facadeSource, v.asType()) + ".class")
                    .collect(Collectors.joining(", "));
            String mhArgs = String.join(", ",
                    targetClassName + ".class",
                    AnnoUtil.escapeStrLiteral(ffmDowncallInfo.methodName()),
                    returnType,
                    listClassName + ".of(" + parameters + ")",
                    String.valueOf(ffmDowncallInfo.critical()));
            b.addLine("case " + ffmDowncallInfo.index() + " -> " + libsClassName + ".mh(" + mhArgs + ");");
        }
        return b.addLine("default -> throw new " + indexOutOfBoundsExceptionClassName + "();")
                .unindent()
                .addLine("};")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private GeneratorBlock downcallMethodBlock(GeneratorSource facadeSource, FfmDowncallInfo ffmDowncallInfo) {
        ExecutableElement ex = ffmDowncallInfo.element();
        String overrideClassName = facadeSource.register(Override.class);
        String throwableClassName = facadeSource.register(Throwable.class);
        String libsClassName = facadeSource.register(Libs.class);
        String returnType = castFfmReturnType(facadeSource, ex.getReturnType());
        String returnStatement = ex.getReturnType().getKind() == TypeKind.VOID ? "" : "return (" + returnType + ") ";
        String parameters = ex.getParameters().stream()
                .map(v -> castFfmParameterType(facadeSource, v.asType()) + " " + v.getSimpleName())
                .collect(Collectors.joining(", "));
        String arguments = ex.getParameters().stream()
                .map(v -> v.getSimpleName().toString())
                .collect(Collectors.joining(", "));
        return new GeneratorBlock()
                .addLine("@" + overrideClassName)
                .addLine("public " + returnType + " " + ex.getSimpleName() + "(" + parameters + ") {")
                .indent()
                .addLine("try {")
                .indent()
                .addLine(returnStatement + "MHS.get(" + ffmDowncallInfo.index() + ").invokeExact(" + arguments + ");")
                .unindent()
                .addLine("} catch (" + throwableClassName + " e) {")
                .indent()
                .addLine("throw " + libsClassName + ".sanitize(e);")
                .unindent()
                .addLine("}")
                .unindent()
                .addLine("}")
                .newLine();
    }

    private String castFfmPrimitive(TypeMirror tm) {
        return switch (tm.getKind()) {
            case BOOLEAN -> "boolean";
            case BYTE    -> "byte";
            case CHAR    -> "char";
            case SHORT   -> "short";
            case INT     -> "int";
            case LONG    -> "long";
            case FLOAT   -> "float";
            case DOUBLE  -> "double";
            default -> null;
        };
    }

    private String castFfmReturnType(GeneratorSource source, TypeMirror tm) {
        if (tm.getKind() == TypeKind.VOID) {
            return "void";
        }
        String primitive = castFfmPrimitive(tm);
        if (primitive != null) {
            return primitive;
        }
        if (processingEnv.getTypeUtils().isSameType(tm, memorySegmentType)) {
            return source.register(MemorySegment.class);
        }
        throw new AnnotationProcessorException("unsupported ffm downcall return type : " + tm);
    }

    private String castFfmParameterType(GeneratorSource source, TypeMirror tm) {
        String primitive = castFfmPrimitive(tm);
        if (primitive != null) {
            return primitive;
        }
        if (tm.getKind() == TypeKind.DECLARED && processingEnv.getTypeUtils().isSameType(tm, memorySegmentType)) {
            return source.register(MemorySegment.class);
        }
        throw new AnnotationProcessorException("unsupported ffm parameter type : " + tm);
    }
}

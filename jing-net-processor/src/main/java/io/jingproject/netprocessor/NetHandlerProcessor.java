package io.jingproject.netprocessor;

import io.jingproject.common.anno.Generated;
import io.jingproject.common.anno.Provider;
import io.jingproject.commonprocess.AnnoUtil;
import io.jingproject.commonprocess.AnnotationProcessorException;
import io.jingproject.commonprocess.GeneratorBlock;
import io.jingproject.commonprocess.GeneratorSource;
import io.jingproject.net.Ch;
import io.jingproject.net.NetHandler;
import io.jingproject.net.NetHandlerFacade;
import io.jingproject.net.NetHandlerable;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import java.util.List;
import java.util.Set;

public final class NetHandlerProcessor extends AbstractProcessor {
    private static final List<Category> CATEGORIES = List.of(
            new Category("TsiHandler", "TsCh", "onChildOptions", "onChildResources",
                    "onChildInboundHandlers", "onChildOutboundHandlers"),
            new Category("TsoHandler", "TsCh", "onClosure"),
            new Category("TiHandler", "TcCh", "onReadabilityChanged", "onWritabilityChanged", "onMsg"),
            new Category("ToHandler", "TcCh", "onMsg", "onClosure"),
            new Category("UiHandler", "UCh", "onReadabilityChanged", "onWritabilityChanged", "onMsg"),
            new Category("UoHandler", "UCh", "onMsg", "onClosure")
    );
    private static final List<Callback> CALLBACKS = List.of(
            new Callback("onInit", NetHandler.ON_INIT_MASK),
            new Callback("onUpdate", NetHandler.ON_UPDATE_MASK),
            new Callback("onTimeout", NetHandler.ON_TIMEOUT_MASK),
            new Callback("onRemove", NetHandler.ON_REMOVE_MASK),
            new Callback("onChildOptions", NetHandler.ON_CHILD_OPTIONS_MASK),
            new Callback("onChildResources", NetHandler.ON_CHILD_RESOURCES_MASK),
            new Callback("onChildInboundHandlers", NetHandler.ON_CHILD_INBOUND_HANDLERS_MASK),
            new Callback("onChildOutboundHandlers", NetHandler.ON_CHILD_OUTBOUND_HANDLERS_MASK),
            new Callback("onReadabilityChanged", NetHandler.ON_READABILITY_CHANGED_MASK),
            new Callback("onWritabilityChanged", NetHandler.ON_WRITABILITY_CHANGED_MASK),
            new Callback("onMsg", NetHandler.ON_MSG_MASK),
            new Callback("onClosure", NetHandler.ON_CLOSURE_MASK)
    );
    private Elements elements;
    private Types types;
    private TypeElement netHandlerType;
    private TypeElement chType;

    @Override
    public synchronized void init(ProcessingEnvironment processingEnv) {
        super.init(processingEnv);
        this.elements = processingEnv.getElementUtils();
        this.types = processingEnv.getTypeUtils();
        this.netHandlerType = elements.getTypeElement(NetHandler.class.getCanonicalName());
        this.chType = elements.getTypeElement(Ch.class.getCanonicalName());
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(NetHandlerable.class.getCanonicalName());
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        if (roundEnv.processingOver()) {
            return true;
        }
        for (Element element : roundEnv.getElementsAnnotatedWith(NetHandlerable.class)) {
            TypeElement handler = AnnoUtil.castTypeElement(element);
            createFacade(handler);
        }
        return true;
    }

    private void createFacade(TypeElement handler) {
        if (handler.getKind() != ElementKind.CLASS) {
            throw new AnnotationProcessorException("only class can be net handler : " + handler.getQualifiedName());
        }
        if (handler.getModifiers().contains(Modifier.ABSTRACT)) {
            throw new AnnotationProcessorException("abstract class can not be net handler : "
                    + handler.getQualifiedName());
        }
        if (!handler.getTypeParameters().isEmpty()) {
            throw new AnnotationProcessorException("net handler can not be generic : " + handler.getQualifiedName());
        }
        Category category = category(handler);
        TypeElement categoryType = category(category);
        TypeElement handlerChType = handlerChType(category);
        ExecutableElement constructor = constructor(handler, handlerChType);
        int mask = mask(handler, categoryType, category);
        GeneratorSource source = new GeneratorSource(handler, "NetHandlerFacade");
        String providerName = source.register(Provider.class);
        String generatedName = source.register(Generated.class);
        String facadeName = source.register(NetHandlerFacade.class);
        String netHandlerName = source.register(NetHandler.class);
        String chName = source.register(Ch.class);
        String handlerName = source.register(handler);
        String handlerType = netHandlerName + "." + category.name + ".class";
        GeneratorBlock block = new GeneratorBlock()
                .addLine("@" + providerName + "(target = " + facadeName + ".class)")
                .addLine("@" + generatedName)
                .addLine("public final class " + source.className() + " implements " + facadeName + " {")
                .indent()
                .addLine("private static final int MASK = " + mask + ";")
                .newLine()
                .addLine("@Override")
                .addLine("public Class<?> handlerType() {")
                .indent()
                .addLine("return " + handlerType + ";")
                .unindent()
                .addLine("}")
                .newLine()
                .addLine("@Override")
                .addLine("public Class<?> implType() {")
                .indent()
                .addLine("return " + handlerName + ".class;")
                .unindent()
                .addLine("}")
                .newLine()
                .addLine("@Override")
                .addLine("public int mask() {")
                .indent()
                .addLine("return MASK;")
                .unindent()
                .addLine("}")
                .newLine()
                .addLine("@Override")
                .addLine("public " + netHandlerName + "<?> newHandler(" + chName + " ch) {")
                .indent()
                .addLine("return new " + handlerName + "((" + chName + "." + category.chName + ") ch);")
                .unindent()
                .addLine("}")
                .unindent()
                .addLine("}")
                .newLine();
        source.addBlock(block);
        source.writeToFiler(processingEnv);
    }

    private Category category(TypeElement handler) {
        for (Category category : CATEGORIES) {
            TypeElement base = category(category);
            if (types.isSubtype(handler.asType(), base.asType())) {
                return category;
            }
        }
        throw new AnnotationProcessorException("class does not extend a net handler : " + handler.getQualifiedName());
    }

    private TypeElement category(Category category) {
        for (Element element : netHandlerType.getEnclosedElements()) {
            if (element.getKind() == ElementKind.CLASS && element.getSimpleName().contentEquals(category.name)) {
                return AnnoUtil.castTypeElement(element);
            }
        }
        throw new AssertionError("net handler category not found : " + category.name);
    }

    private TypeElement handlerChType(Category category) {
        for (Element element : chType.getEnclosedElements()) {
            if (element.getKind() == ElementKind.CLASS && element.getSimpleName().contentEquals(category.chName)) {
                return AnnoUtil.castTypeElement(element);
            }
        }
        throw new AssertionError("net channel type not found : " + category.chName);
    }

    private ExecutableElement constructor(TypeElement handler, TypeElement ch) {
        ExecutableElement found = null;
        for (Element element : handler.getEnclosedElements()) {
            if (element.getKind() != ElementKind.CONSTRUCTOR) {
                continue;
            }
            ExecutableElement constructor = AnnoUtil.castExecutableElement(element);
            if (constructor.getModifiers().contains(Modifier.PRIVATE)) {
                continue;
            }
            if (constructor.getParameters().size() != 1) {
                continue;
            }
            TypeMirror parameter = constructor.getParameters().getFirst().asType();
            if (types.isSameType(parameter, ch.asType())) {
                if (found != null) {
                    throw new AnnotationProcessorException("duplicate net handler constructor : "
                            + handler.getQualifiedName());
                }
                found = constructor;
            }
        }
        if (found == null) {
            throw new AnnotationProcessorException("net handler must declare a constructor with "
                    + ch.getQualifiedName() + " : " + handler.getQualifiedName());
        }
        return found;
    }

    private int mask(TypeElement handler, TypeElement categoryType, Category category) {
        int mask = 0;
        for (Callback callback : CALLBACKS) {
            if (!category.callbacks.contains(callback.name) && !isBaseCallback(callback.name)) {
                continue;
            }
            if (overrides(handler, categoryType, callback.name)) {
                mask |= callback.mask;
            }
        }
        return mask;
    }

    private static boolean isBaseCallback(String name) {
        return name.equals("onInit") || name.equals("onUpdate") || name.equals("onTimeout")
                || name.equals("onRemove");
    }

    private boolean overrides(TypeElement handler, TypeElement categoryType, String name) {
        ExecutableElement baseMethod = null;
        for (Element element : elements.getAllMembers(categoryType)) {
            if (element.getKind() == ElementKind.METHOD && element.getSimpleName().contentEquals(name)) {
                baseMethod = AnnoUtil.castExecutableElement(element);
                break;
            }
        }
        if (baseMethod == null) {
            return false;
        }
        for (Element element : elements.getAllMembers(handler)) {
            if (element.getKind() != ElementKind.METHOD || !element.getSimpleName().contentEquals(name)) {
                continue;
            }
            ExecutableElement method = AnnoUtil.castExecutableElement(element);
            if (!method.equals(baseMethod) && elements.overrides(method, baseMethod, handler)) {
                return true;
            }
        }
        return false;
    }

    private record Category(String name, String chName, Set<String> callbacks) {
        private Category(String name, String chName, String... callbacks) {
            this(name, chName, Set.of(callbacks));
        }
    }

    private record Callback(String name, int mask) {
    }
}

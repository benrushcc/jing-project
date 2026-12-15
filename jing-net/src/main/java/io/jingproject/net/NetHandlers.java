package io.jingproject.net;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

public final class NetHandlers {
    private static final Map<Class<?>, NetHandlerFacade> SI;
    private static final Map<Class<?>, NetHandlerFacade> SO;
    private static final Map<Class<?>, NetHandlerFacade> TI;
    private static final Map<Class<?>, NetHandlerFacade> TO;
    private static final Map<Class<?>, NetHandlerFacade> UI;
    private static final Map<Class<?>, NetHandlerFacade> UO;

    static {
        List<NetHandlerFacade> facades = ServiceLoader.load(NetHandlerFacade.class).stream().map(ServiceLoader.Provider::get).toList();
        Map<Class<?>, NetHandlerFacade> si = new HashMap<>();
        Map<Class<?>, NetHandlerFacade> so = new HashMap<>();
        Map<Class<?>, NetHandlerFacade> ti = new HashMap<>();
        Map<Class<?>, NetHandlerFacade> to = new HashMap<>();
        Map<Class<?>, NetHandlerFacade> ui = new HashMap<>();
        Map<Class<?>, NetHandlerFacade> uo = new HashMap<>();
        for (NetHandlerFacade facade : facades) {
            Class<?> handlerType = facade.handlerType();
            Map<Class<?>, NetHandlerFacade> map;
            if (handlerType == NetHandler.TsiHandler.class) {
                map = si;
            } else if (handlerType == NetHandler.TsoHandler.class) {
                map = so;
            } else if (handlerType == NetHandler.TiHandler.class) {
                map = ti;
            } else if (handlerType == NetHandler.ToHandler.class) {
                map = to;
            } else if (handlerType == NetHandler.UiHandler.class) {
                map = ui;
            } else if (handlerType == NetHandler.UoHandler.class) {
                map = uo;
            } else {
                throw new ExceptionInInitializerError("failed so match handler domain : " + handlerType.getCanonicalName());
            }
            if (map.put(facade.implType(), facade) != null) {
                throw new ExceptionInInitializerError("duplicate net handler facade : " + facade.getClass().getCanonicalName());
            }
        }
        SI = Map.copyOf(si);
        SO = Map.copyOf(so);
        TI = Map.copyOf(ti);
        TO = Map.copyOf(to);
        UI = Map.copyOf(ui);
        UO = Map.copyOf(uo);
    }

    private NetHandlers() {
        throw new UnsupportedOperationException("utility class");
    }

    public static NetHandlerFacade siFacade(Class<?> implType) {
        return SI.get(implType);
    }

    public static NetHandlerFacade soFacade(Class<?> implType) {
        return SO.get(implType);
    }

    public static NetHandlerFacade tiFacade(Class<?> implType) {
        return TI.get(implType);
    }

    public static NetHandlerFacade toFacade(Class<?> implType) {
        return TO.get(implType);
    }

    public static NetHandlerFacade uiFacade(Class<?> implType) {
        return UI.get(implType);
    }

    public static NetHandlerFacade uoFacade(Class<?> implType) {
        return UO.get(implType);
    }

    public static NetHandlerFacade facade(Class<?> implType) {
        NetHandlerFacade facade = SI.get(implType);
        if (facade == null) {
            facade = SO.get(implType);
        }
        if (facade == null) {
            facade = TI.get(implType);
        }
        if (facade == null) {
            facade = TO.get(implType);
        }
        if (facade == null) {
            facade = UI.get(implType);
        }
        if (facade == null) {
            facade = UO.get(implType);
        }
        return facade;
    }
}

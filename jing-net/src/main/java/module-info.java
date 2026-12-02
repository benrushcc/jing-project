module jing.net {
    requires transitive jing.common;
    requires transitive jing.ffm;
    requires transitive jing.bindings;

    uses io.jingproject.net.NetHandlerFacade;

    exports io.jingproject.net;
}
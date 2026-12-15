module jing.common {
    requires jdk.incubator.json;
    requires static jdk.incubator.vector;
    exports io.jingproject.common.anno;
    exports io.jingproject.common;
    exports io.jingproject.common.conf to jing.commontest;
    exports io.jingproject.common.log;
    uses io.jingproject.common.log.LoggerFacade;
    uses io.jingproject.common.ConfigurationFacade;
}

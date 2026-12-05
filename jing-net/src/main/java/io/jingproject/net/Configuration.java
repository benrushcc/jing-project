package io.jingproject.net;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import java.util.Map;

public abstract class Configuration<T extends Configuration<T>> {
    private static final VarHandle SEQ_VH;
    @SuppressWarnings("unused")
    private static volatile int SEQ;
    protected int seq = -1;
    protected Loc local = null;
    protected Map<String, NetOption> options = null;
    protected List<Object> resources = null;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(Configuration.class, MethodHandles.lookup());
            SEQ_VH = lookup.findStaticVarHandle(Configuration.class, "SEQ", int.class);
        } catch (Throwable t) {
            throw new ExceptionInInitializerError(t);
        }
    }

    protected static int nextSeq() {
        return (int) SEQ_VH.getAndAdd(1);
    }

    @SuppressWarnings("unchecked")
    protected final T self() {
        return (T) this;
    }

    public T seq(int seq) {
        if(this.seq >= 0) {
            throw new NetException("seq already assigned");
        }
        this.seq = seq;
        return self();
    }

    public T local(Loc local) {
        if(this.local != null) {
            throw new NetException("local already assigned");
        }
        this.local = local;
        return self();
    }

    public T options(Map<String, NetOption> options) {
        if(this.options != null) {
            throw new NetException("options already assigned");
        }
        this.options = options;
        return self();
    }

    public T resources(List<Object> resources) {
        if(this.resources != null) {
            throw new NetException("resources already assigned");
        }
        this.resources = resources;
        return self();
    }


}

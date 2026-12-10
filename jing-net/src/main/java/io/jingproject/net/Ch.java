package io.jingproject.net;

import java.time.Duration;
import java.util.List;

public abstract class Ch {
    private static class Node {
        private final Class<?> clazz;
        private final Object data;
        private Node next;

        Node(Class<?> clazz, Object data) {
            this.clazz = clazz;
            this.data = data;
        }
    }

    private Node head;

    public <T> T data(Class<T> clazz) {
        Node current = head;
        while (current != null) {
            if (current.clazz == clazz) {
                return clazz.cast(current.data);
            }
            current = current.next;
        }
        return null;
    }

    public <T> boolean setData(Class<T> clazz, T data) {
        Node current = head;
        while (current != null) {
            if (current.clazz == clazz) {
                return false;
            }
            current = current.next;
        }
        Node node = new Node(clazz, data);
        node.next = head;
        head = node;
        return true;
    }

    public void inboundTimeout(Object data, Duration timeout) {

    }

    public void outboundTimeout(Object data, Duration timeout) {

    }

    public void close() {

    }

    public void close(List<Failure> failures) {

    }

    public static final class TsCh extends Ch {
    }

    public static final class TcCh extends Ch {
        public void subscribeRead() {

        }

        public void unsubscribeRead() {

        }

        public void subscribeWrite() {

        }

        public void unsubscribeWrite() {

        }

    }

    public static final class UCh extends Ch {
        public void subscribeRead() {

        }

        public void unsubscribeRead() {

        }

        public void subscribeWrite() {

        }

        public void unsubscribeWrite() {

        }
    }
}

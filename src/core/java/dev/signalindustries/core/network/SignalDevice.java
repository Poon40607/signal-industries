package dev.signalindustries.core.network;

import dev.signalindustries.core.network.PortSpec.Direction;
import dev.signalindustries.core.signal.AnalogSignal;
import java.util.List;
import java.util.Objects;

/** Handle for a device in a {@link SignalEngine}. */
public final class SignalDevice {
    final SignalEngine engine;
    final DeviceLogic logic;
    final List<Port> ports;
    final DeviceLogic.Ports access = new Access();
    boolean removed;
    /** It has thrown an exception and does not run any more. */
    boolean failed;

    SignalDevice(SignalEngine engine, long region, DeviceLogic logic, List<PortSpec> specs) {
        this.engine = engine;
        this.logic = Objects.requireNonNull(logic);
        this.ports = specs.stream().map(spec -> new Port(engine, region, this, spec)).toList();
    }

    /** The graph node to connect cables to, in the order the ports were declared. */
    public SignalNode port(int index) {
        return ports.get(index);
    }

    private final class Access implements DeviceLogic.Ports {
        @Override
        public AnalogSignal read(int inputPort) {
            AnalogSignal value = require(inputPort, Direction.INPUT).value;
            return value == null ? AnalogSignal.ZERO : value;
        }

        @Override
        public boolean hasSignal(int inputPort) {
            return require(inputPort, Direction.INPUT).value != null;
        }

        @Override
        public void write(int outputPort, AnalogSignal value) {
            require(outputPort, Direction.OUTPUT).write(Objects.requireNonNull(value));
        }

        @Override
        public void stop(int outputPort) {
            require(outputPort, Direction.OUTPUT).stop();
        }

        private Port require(int index, Direction direction) {
            Port port = ports.get(index);
            if (port.spec.direction() != direction) {
                throw new IllegalArgumentException("Port " + index + " is not an " + direction);
            }
            return port;
        }
    }
}

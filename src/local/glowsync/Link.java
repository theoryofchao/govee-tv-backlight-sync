package local.glowsync;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.UUID;
import java.util.concurrent.*;

/** One encrypted Bluetooth session. Every method blocks, so use it from a worker thread. */
final class Link extends BluetoothGattCallback {
    private static UUID uuid(String end) { return UUID.fromString("00010203-0405-0607-0809-0a0b0c0d" + end); }
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final BlockingQueue<Object[]> events = new LinkedBlockingQueue<>();
    private final BlockingQueue<byte[]> inbox = new LinkedBlockingQueue<>();
    private final Protocol protocol = new Protocol();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic out;
    private volatile String down;
    int mtu;

    static BluetoothDevice find(Context context, long ms) throws IOException, InterruptedException {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) throw new IOException("no Bluetooth adapter on this device");
        BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) throw new IOException("the TV's Bluetooth is off");
        BlockingQueue<ScanResult> found = new LinkedBlockingQueue<>();
        ScanCallback callback = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult result) {
                String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
                if (name == null) name = result.getDevice().getName();
                if (name != null && name.toUpperCase().contains("H2A41")) found.add(result);
            }
        };
        scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback);
        try {
            ScanResult result = found.poll(ms, TimeUnit.MILLISECONDS);
            if (result == null) throw new IOException("strip not heard in " + ms / 1000 + " s");
            SyncService.log("Heard the strip, signal " + result.getRssi());
            return result.getDevice();
        } finally {
            scanner.stopScan(callback);
        }
    }

    Link(Context context, BluetoothDevice device) throws IOException, InterruptedException, GeneralSecurityException {
        try {
            gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE);
            await("connected", 10000);
            gatt.requestMtu(512);
            await("mtu", 5000);
            gatt.discoverServices();
            await("services", 10000);
            BluetoothGattService service = gatt.getService(uuid("1910"));
            if (service == null) throw new IOException("Govee service missing");
            out = service.getCharacteristic(uuid("2b11"));
            BluetoothGattCharacteristic in = service.getCharacteristic(uuid("2b10"));
            gatt.readCharacteristic(service.getCharacteristic(uuid("2b12")));
            byte[] marker = (byte[]) await("read", 5000);
            if (marker.length < 2 || marker[0] != 1 || marker[1] != 2) throw new IOException("not a V2 device");
            gatt.setCharacteristicNotification(in, true);
            gatt.writeDescriptor(in.getDescriptor(CCCD), BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            await("descriptor", 5000);
            SyncService.log("Fast mode accepted by Android: "
                    + gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH));
            write(protocol.hello());
            protocol.welcome(next(5000));
        } catch (IOException | InterruptedException | GeneralSecurityException | RuntimeException e) {
            close();
            throw e;
        }
    }

    void close() {
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
        }
    }

    private Object await(String name, long ms) throws IOException, InterruptedException {
        long end = System.nanoTime() + ms * 1000000;
        while (true) {
            Object[] event = events.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS);
            if (down != null) throw new IOException(down);
            if (event == null) throw new IOException("no answer: " + name);
            if (event[0].equals(name)) {
                if ((int) event[1] != BluetoothGatt.GATT_SUCCESS) throw new IOException(name + " failed, status " + event[1]);
                return event[2];
            }
        }
    }

    private void write(byte[] data) throws IOException, InterruptedException {
        if (down != null) throw new IOException(down);
        int status = gatt.writeCharacteristic(out, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        if (status != BluetoothStatusCodes.SUCCESS) throw new IOException("write refused, status " + status);
        await("write", 5000);
    }

    /** Next raw notification. */
    private byte[] next(long ms) throws IOException, InterruptedException {
        byte[] data = inbox.poll(ms, TimeUnit.MILLISECONDS);
        if (down != null) throw new IOException(down);
        if (data == null) throw new IOException("the strip stopped answering");
        return data;
    }

    void send(byte[] frame) throws IOException, InterruptedException, GeneralSecurityException {
        write(protocol.seal(frame));
    }

    boolean hasReply() { return !inbox.isEmpty(); }

    /** Waits for the reply to `aa command [page]` and returns what follows the command byte. */
    byte[] reply(int command, int page, long ms) throws IOException, InterruptedException, GeneralSecurityException {
        long end = System.nanoTime() + ms * 1000000;
        while (true) {
            byte[] plain = protocol.open(next(Math.max(1, (end - System.nanoTime()) / 1000000)));
            if (plain.length == 20 && plain[0] == (byte) 0xAA && (plain[1] & 255) == command
                    && (page == 0 || plain[2] == page))
                return java.util.Arrays.copyOfRange(plain, 2, 19);
        }
    }

    byte[] ask(int command, int page) throws IOException, InterruptedException, GeneralSecurityException {
        inbox.clear();
        send(Protocol.frame(0xAA, command, page));
        return reply(command, page, 5000);
    }

    private void event(String name, int status, Object value) { events.add(new Object[] {name, status, value}); }

    @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
        if (state == BluetoothProfile.STATE_CONNECTED) {
            event("connected", status, null);
        } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
            down = "disconnected, status " + status;
            event("down", status, null);  // wake whoever is waiting
            inbox.add(new byte[0]);
        }
    }
    @Override public void onMtuChanged(BluetoothGatt g, int value, int status) { mtu = value; event("mtu", status, null); }
    @Override public void onServicesDiscovered(BluetoothGatt g, int status) { event("services", status, null); }
    @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int status) { event("read", status, value); }
    @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { event("descriptor", status, null); }
    @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) { event("write", status, null); }
    @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) { inbox.add(value); }
}

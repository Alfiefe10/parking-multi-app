import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Manda a la app el aviso de Bluetooth que daría un coche. El emulador no tiene
 * coche, y ese aviso solo lo puede mandar el sistema o el administrador.
 *
 *     app_process / Aviso com.alfiefe.parking.prueba ACL_DISCONNECTED AA:BB:CC:DD:EE:FF
 */
public class Aviso {
    public static void main(String[] args) throws Exception {
        Intent intent = new Intent("android.bluetooth.device.action." + args[1])
                .setPackage(args[0])
                .putExtra(BluetoothDevice.EXTRA_DEVICE, device(args[2]))
                .putExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_BREDR);

        Object system = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        for (Method method : Class.forName("android.app.IActivityManager").getMethods()) {
            if (method.getName().equals("broadcastIntentWithFeature")) {
                System.out.println(args[1] + ": " + method.invoke(system, arguments(method, intent)));
                return;
            }
        }
        throw new NoSuchMethodException("broadcastIntentWithFeature");
    }

    private static BluetoothDevice device(String address) throws Exception {
        for (Constructor<?> constructor : BluetoothDevice.class.getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length == 0 || types[0] != String.class) continue;
            constructor.setAccessible(true);
            return (BluetoothDevice) (types.length == 1 ? constructor.newInstance(address) : constructor.newInstance(address, 0));
        }
        throw new NoSuchMethodException("BluetoothDevice");
    }

    /** Los enteros son, por orden, el código de resultado, la operación (-1, ninguna) y el usuario. */
    private static Object[] arguments(Method method, Intent intent) {
        int[] numbers = {0, -1, 0};
        int next = 0;
        Class<?>[] types = method.getParameterTypes();
        Object[] values = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            if (types[i] == Intent.class) values[i] = intent;
            else if (types[i] == int.class) values[i] = numbers[next++];
            else if (types[i] == boolean.class) values[i] = false;
        }
        return values;
    }
}

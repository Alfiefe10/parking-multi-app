"""Recorre la app en un emulador: añade un coche, aparca y guarda capturas.

    python android/recorrido/recorrido.py app.apk capturas/
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

PACKAGE = "com.alfiefe.parking.prueba"
apk, out = sys.argv[1], Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)


def adb(*args, binary=False):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=60)
    return result.stdout if binary else result.stdout.decode(errors="replace")


def screen():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    text = adb("shell", "cat", "/sdcard/ui.xml")
    return list(ET.fromstring(text[text.index("<?xml"):]).iter("node")) if "<?xml" in text else []


def find(label, wait=20):
    limit = time.time() + wait
    while time.time() < limit:
        nodes = screen()
        # El emulador recién arrancado va lento y a veces se queja otra app: se le dice que espere.
        if any("isn't responding" in (n.get("text") or "") for n in nodes) and label != "Wait":
            tap("Wait")
            continue
        for node in nodes:
            if label.lower() in ((node.get("text") or "").lower(), (node.get("content-desc") or "").lower()):
                return node
        time.sleep(1)
    shot("fallo")
    seen = [n.get("text") for n in screen() if n.get("text")]
    crash = adb("logcat", "-d", "-b", "crash")
    sys.exit(f"No aparece «{label}». En pantalla: {seen}\n{crash[-4000:]}")


def tap(label):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(label).get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def shot(name):
    time.sleep(1)
    (out / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))


adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
print(adb("install", "-r", apk))
adb("emu", "geo", "fix", "-3.7038", "40.4168")
adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/com.alfiefe.parking.ui.MainActivity")

# Los permisos, como los da una persona: un botón y van saliendo seguidos.
find("Antes de empezar")
shot("0-permisos")
tap("Dar permisos")
tap("Allow")  # dispositivos cercanos
tap("While using the app")
tap("Abrir el permiso")
tap("Allow all the time")
adb("shell", "input", "keyevent", "BACK")
tap("Allow")  # notificaciones
find("Let app always run in background?")
shot("0-bateria")
tap("Allow")
tap("Empezar")

find("Aparca y olvídate")
shot("1-bienvenida")
tap("Añadir mi coche")
shot("2-anadir")
tap("Sin Bluetooth: lo apunto yo")
find("Aún no hay ningún sitio guardado")
tap("He aparcado aquí")
# El emulador solo da posición cuando se le manda.
for step in range(12):
    adb("emu", "geo", "fix", "-3.7038", f"{40.4168 + step * 1e-6:.6f}")
    time.sleep(1)
find("Ir al coche", wait=60)
shot("3-coche")

# Las coordenadas guardadas, que se ven al enviarlas, tienen que ser las del emulador.
tap("Enviar")
time.sleep(3)
shared = " ".join(n.get("text") or "" for n in screen())
shot("3b-enviar")
adb("shell", "input", "keyevent", "BACK")
point = re.search(r"(-?\d+\.\d+),(-?\d+\.\d+)", shared)
if not point:
    sys.exit(f"No se ven las coordenadas al enviar: {shared}")
lat, lon = map(float, point.groups())
print(f"Guardado en {lat}, {lon}")
if abs(lat - 40.4168) > 0.0005 or abs(lon + 3.7038) > 0.0005:
    print(adb("shell", "dumpsys", "location")[:6000])
    sys.exit("La posición guardada no es la del emulador")

tap("Detalles")
tap("−2")
tap("Guardar")
time.sleep(1)
shot("4-con-planta")
tap("Ajustes")
find("Mis sitios")
shot("5-ajustes")

# Restaurar una copia de la app anterior compartiéndola.
with zipfile.ZipFile(out / "copia.zip", "w") as copy:
    copy.writestr("meta.json", '{"formato":1}')
    copy.writestr("data/vehicles.json", '{"schema":3,"vehicles":[{"id":"ibiza","name":"Ibiza","btMac":"AA:BB:CC:DD:EE:FF"}]}')
    copy.writestr("data/history/ibiza.jsonl", '{"vehicleId":"ibiza","t":1700000000000,"lat":40.4,"lon":-3.7}\n')
adb("push", str(out / "copia.zip"), "/sdcard/Download/copia.zip")
adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
time.sleep(3)
rows = adb("shell", "content", "query", "--uri", "content://media/external/file", "--projection", "_id:_display_name")
media = re.search(r"_id=(\d+), _display_name=copia\.zip", rows)
if not media:
    sys.exit("El emulador no ve la copia")
adb("shell", "input", "keyevent", "BACK")


def share(uri):
    print(adb("shell", "am", "start", "-W", "-a", "android.intent.action.SEND", "-t", "application/zip",
              "--eu", "android.intent.extra.STREAM", uri, "-n", f"{PACKAGE}/com.alfiefe.parking.ui.MainActivity", "2>&1"))


# Sin permiso para leerla, avisa y no se cierra.
share(f"content://media/external/file/{media.group(1)}")
find("No se ha podido abrir el archivo")

# Desde aquí no se puede prestar a la app un archivo ajeno: se deja la copia donde ya puede leerla.
adb("root")
adb("wait-for-device")
cache = f"/data/data/{PACKAGE}/cache"
owner, label = adb("shell", "stat", "-c", "'%u:%g %C'", cache).split()
adb("shell", f"mkdir -p {cache}/registro && cp /sdcard/Download/copia.zip {cache}/registro/ "
             f"&& chown -R {owner} {cache}/registro && chcon -R {label} {cache}/registro")
print(adb("shell", "ls", "-lZ", f"{cache}/registro", "2>&1"))
share(f"content://{PACKAGE}.fileprovider/registro/copia.zip")
find("Ibiza")
shot("6-restaurada")

# Subirse al coche. El Ibiza de la copia tiene un Bluetooth inventado.
sdk = Path(os.environ["ANDROID_HOME"])
newest = lambda pattern: str(max(sdk.glob(pattern), key=lambda p: [int(n) for n in re.findall(r"\d+", p.parts[-2])]))
source = Path(__file__).with_name("Aviso.java")
subprocess.run(["javac", "--release", "17", "-cp", newest("platforms/*/android.jar"), "-d", str(out / "aviso"), str(source)], check=True)
subprocess.run([newest("build-tools/*/d8"), "--min-api", "31", "--output", str(out), str(out / "aviso" / "Aviso.class")], check=True)
adb("push", str(out / "classes.dex"), "/data/local/tmp/aviso.dex")
LOG = f"/sdcard/Android/data/{PACKAGE}/files/registro.txt"


def car(event):
    print(adb("shell", "CLASSPATH=/data/local/tmp/aviso.dex", "app_process", "/", "Aviso", PACKAGE, event, "AA:BB:CC:DD:EE:FF", "2>&1"))


car("ACL_CONNECTED")
trip = time.time()

# Copia automática a una carpeta elegida: la primera al elegirla y otra al cambiar algo.
adb("shell", "mkdir", "-p", "/sdcard/Backups")
tap("Ajustes")
tap("Elegir carpeta")
tap("Backups")
tap("Use this folder")
tap("Allow")
find("En «Backups»")
time.sleep(3)
shot("7-copia-automatica")


def auto_backup():
    names = adb("shell", "ls", "/sdcard/Backups").split()
    if len(names) != 1 or not re.fullmatch(r"ParkingMulti-auto-\d{4}-\d\d-\d\d\.zip", names[0]):
        sys.exit(f"Debería haber una copia automática: {names}")
    adb("pull", f"/sdcard/Backups/{names[0]}", str(out / "auto.zip"))
    with zipfile.ZipFile(out / "auto.zip") as copy:
        return copy.read("data.json").decode()


first = auto_backup()
if "Ibiza" not in first or "Mi coche" not in first:
    sys.exit("A la copia automática le faltan coches")
adb("shell", "input", "keyevent", "BACK")
tap("Mi coche")
tap("Detalles")
tap("−1")
tap("Guardar")
limit = time.time() + 150
while auto_backup() == first:
    if time.time() > limit:
        sys.exit("La copia automática no se ha puesto al día")
    time.sleep(5)
print("Copia automática al día")

def wait_log(text, times=1, wait=70):
    """Espera a que la app lo apunte, moviendo un poco el GPS: el emulador solo da posición cuando se le manda."""
    limit = time.time() + wait
    while time.time() < limit:
        adb("emu", "geo", "fix", "-3.6900", f"{40.4300 + (time.time() % 10) * 1e-6:.6f}")
        log = adb("shell", "cat", LOG)
        if log.count(text) >= times:
            return
        time.sleep(1)
    sys.exit(f"La app no ha apuntado «{text}»:\n{log[-3000:]}\n{adb('logcat', '-d', '-b', 'crash')[-3000:]}")


# Bajarse con la app cerrada, tras un viaje de más de tres minutos: con menos, la app pregunta.
adb("shell", "input", "keyevent", "HOME")
time.sleep(max(2, trip + 190 - time.time()))
adb("shell", "am", "kill", PACKAGE)
time.sleep(1)
print("Proceso antes del aviso:", adb("shell", "pidof", PACKAGE).strip() or "ninguno")
car("ACL_DISCONNECTED")
wait_log("Ibiza: CONFIRMED")
if "Ibiza" not in adb("shell", "dumpsys", "notification", "--noredact"):
    sys.exit("No ha salido el aviso de aparcamiento guardado")
print("Guardado solo, con la app cerrada")

# Era un corte: el coche vuelve a conectar enseguida. Y luego sí se aparca.
car("ACL_CONNECTED")
wait_log("era un corte, anulo lo guardado")
car("ACL_DISCONNECTED")
wait_log("Ibiza: CONFIRMED", times=2)
print("Un corte se anula y el aparcamiento de después se guarda")
print(adb("shell", "tail", "-n", "60", LOG))
adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/com.alfiefe.parking.ui.MainActivity")
shot("8-aparcado-solo")

crash = adb("logcat", "-d", "-b", "crash")
if PACKAGE in crash:
    sys.exit(crash)
print("Recorrido completo")

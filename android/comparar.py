"""Compara lo que han guardado la app anterior y la nueva en el mismo móvil.

    python3 android/comparar.py [serie de adb]
    python3 android/comparar.py --archivos anterior.txt nueva.txt

Empareja los aparcamientos por hora y dice a cuántos metros están uno del otro,
cuáles tiene solo una de las dos, cuáles decidió no guardar la nueva y qué errores ha apuntado cada una.
"""
import math
import re
import subprocess
import sys
from datetime import datetime, timedelta
from pathlib import Path

LOG = "/sdcard/Android/data/{}/files/registro.txt"
MARGIN = timedelta(minutes=3)
TIME = r"^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) "
OLD = re.compile(TIME + r"\[(?:captura|manual)\] (?:guardado )?(.+?)(?: ±| en la zona).*?(-?\d+\.\d+),(-?\d+\.\d+)")
NEW = re.compile(TIME + r"(.+?)(?:, a mano)?: (?:(CONFIRMED|DOUBTFUL) (\w*) ?)?(?:Place\(lat=(-?[\d.E-]+), lon=(-?[\d.E-]+)|null(?:, a los | de \d))")
# No dice de qué coche es: solo se puede emparejar por la hora.
NOT_SAVED = re.compile(TIME + "Nada que guardar")
TROUBLE = re.compile(r"ERROR|FALLO|Fallo|no deja|no permitido|Sin permiso|sin ubicación|sin terminar|reintento")


def read(package, serial):
    adb = ["adb", *(["-s", serial] if serial else [])]
    done = subprocess.run([*adb, "shell", "cat", LOG.format(package)], capture_output=True, timeout=60)
    if done.returncode:
        sys.exit(f"No se puede leer el registro de {package}: {(done.stderr or done.stdout).decode().strip()}")
    return done.stdout.decode()


def distance(a, b):
    y = math.radians(b[0] - a[0])
    x = math.radians(b[1] - a[1]) * math.cos(math.radians(a[0]))
    return math.hypot(x, y) * 6_371_000


def old_parkings(text):
    found = filter(None, map(OLD.match, text.splitlines()))
    return [(datetime.fromisoformat(m[1]), m[2], (float(m[3]), float(m[4])), "") for m in found]


def new_parkings(text):
    found = filter(None, map(NEW.match, text.splitlines()))
    return [(datetime.fromisoformat(m[1]), m[2], (float(m[5]), float(m[6])) if m[5] else None, m[4] or "") for m in found]


def nearest(times, at):
    near = [t for t in times if abs(t - at) <= MARGIN]
    return min(near, key=lambda t: abs(t - at), default=None)


def compare(old_text, new_text):
    old, new = old_parkings(old_text), new_parkings(new_text)
    # Hasta que las dos no estaban en marcha no hay nada que comparar.
    starts = [re.search(TIME, text, re.M) for text in (old_text, new_text)]
    if not all(starts):
        sys.exit("Una de las dos apps todavía no ha apuntado nada")
    since = max(datetime.fromisoformat(m[1]) for m in starts)
    old, new = ([p for p in parkings if p[0] >= since] for parkings in (old, new))

    not_saved = [datetime.fromisoformat(m[1]) for m in map(NOT_SAVED.match, new_text.splitlines()) if m]

    print(f"Desde {since:%Y-%m-%d %H:%M}: anterior {len(old)}, nueva {len(new)}\n")
    distances = []
    for parking in old:
        line = f"{parking[0]:%Y-%m-%d %H:%M}  {parking[1]}:"
        at = nearest([p[0] for p in new if p[1] == parking[1]], parking[0])
        if at is None:
            decided = nearest(not_saved, parking[0])
            if decided is None:
                print(line, "SOLO LA ANTERIOR")
            else:
                not_saved.remove(decided)
                print(line, "la nueva decidió no guardarlo (volvió a conectar o no se ha movido)")
            continue
        match = next(p for p in new if p[0] == at and p[1] == parking[1])
        new.remove(match)
        if match[2] is None:
            print(line, f"la nueva lo guardó sin posición {match[3]}".rstrip())
            continue
        distances.append(distance(parking[2], match[2]))
        print(line, f"a {distances[-1]:.0f} m {match[3]}".rstrip())
    for parking in new:
        print(f"{parking[0]:%Y-%m-%d %H:%M}  {parking[1]}: SOLO LA NUEVA {parking[3]}".rstrip())
    if distances:
        distances.sort()
        print(f"\nCoinciden {len(distances)}. Diferencia mediana {distances[len(distances) // 2]:.0f} m, máxima {distances[-1]:.0f} m")
    for name, text in (("anterior", old_text), ("nueva", new_text)):
        lines = [line for line in text.splitlines() if TROUBLE.search(line)]
        print(f"\nProblemas en la {name}: {len(lines)}", *lines[-20:], sep="\n  ")


if __name__ == "__main__":
    if sys.argv[1:2] == ["--archivos"]:
        compare(*(Path(p).read_text(encoding="utf-8") for p in sys.argv[2:4]))
    else:
        phone = sys.argv[1] if len(sys.argv) > 1 else None
        compare(read("com.alfiefe.parking", phone), read("com.alfiefe.parking.prueba", phone))

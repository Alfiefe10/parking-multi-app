"""Pruebas de comparar.py, con registros inventados: python3 android/test_comparar.py"""
import contextlib
import io
import unittest

from comparar import compare

OLD_START = "2030-01-01 08:00:00.000 [app] arranca\n"
NEW_START = "2030-01-01 08:00:00.000 Arranca 1.0.0\n"
OLD = "2030-01-01 10:00:20.000 [captura] guardado Coche ±8 m en 10.00000,20.00000, medido en 20 s\n"


def output(old, new):
    text = io.StringIO()
    with contextlib.redirect_stdout(text):
        compare(OLD_START + old, NEW_START + new)
    return text.getvalue()


class CompararTest(unittest.TestCase):
    def test_con_posicion_dice_la_distancia(self):
        text = output(OLD, "2030-01-01 10:00:30.000 Coche: CONFIRMED  Place(lat=10.0, lon=20.0, accuracyM=5.0), a los 30 s con 4 posiciones\n")
        self.assertIn("Coche: a 0 m", text)
        self.assertIn("Coinciden 1.", text)

    def test_guardado_sin_posicion_no_es_un_viaje_perdido(self):
        text = output(OLD, "2030-01-01 10:00:45.000 Coche: DOUBTFUL NO_SIGNAL null, a los 45 s con 0 posiciones\n")
        self.assertNotIn("SOLO LA ANTERIOR", text)
        self.assertNotIn("SOLO LA NUEVA", text)
        self.assertIn("anterior 1, nueva 1", text)
        self.assertIn("la nueva lo guardó sin posición NO_SIGNAL", text)

    def test_a_mano_sin_posicion(self):
        text = output("", "2030-01-01 10:00:45.000 Coche, a mano: null de 0 posiciones\n")
        self.assertIn("Coche: SOLO LA NUEVA", text)

    def test_decidir_no_guardar_no_es_un_viaje_perdido(self):
        text = output(OLD, "2030-01-01 10:00:45.000 Nada que guardar: el coche ha vuelto a conectar o no se ha movido\n")
        self.assertNotIn("SOLO LA ANTERIOR", text)
        self.assertIn("la nueva decidió no guardarlo", text)

    def test_una_decision_solo_explica_un_aparcamiento(self):
        text = output(
            OLD + OLD.replace("10:00:20", "10:01:20"),
            "2030-01-01 10:00:45.000 Nada que guardar: el coche ha vuelto a conectar o no se ha movido\n",
        )
        self.assertEqual(1, text.count("SOLO LA ANTERIOR"))

    def test_si_la_nueva_no_apunta_nada_es_un_viaje_perdido(self):
        self.assertIn("SOLO LA ANTERIOR", output(OLD, "2030-01-01 11:30:00.000 Nada que guardar: el coche ha vuelto a conectar o no se ha movido\n"))
        self.assertIn("SOLO LA ANTERIOR", output(OLD, "2030-01-01 10:00:45.000 Calle: sin respuesta\n"))


if __name__ == "__main__":
    unittest.main()

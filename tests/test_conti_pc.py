import json
import os
import tempfile
import threading
import types
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest.mock import patch

import avvia_myMoney as app
import conti_pc

DOC = {"anno": 2026, "movimenti": [], "estratti": []}


class ContiPcTest(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.TemporaryDirectory()
        self.addCleanup(self.t.cleanup)
        self.d = Path(self.t.name) / "cassetto"
        self.d.mkdir()
        self.pf = types.SimpleNamespace(dir=str(self.d), remoto=None)
        self.c = conti_pc.Conti(self.pf, self.t.name, None)

    def test_conti_dentro_mymoney(self):
        (self.d / "2026.json").write_text(json.dumps({**DOC, "x": 9}), encoding="utf-8")  # quello nella cartella non conta e non si tocca
        self.assertIsNone(self.c.elenco("2026")["json"])
        (self.d / "2026").mkdir()
        (self.d / "2026" / "EC Q1 2026.pdf").write_bytes(b"%PDF")
        (self.d / "2023").mkdir()  # solo PDF: l'anno si può scegliere, il file non c'è ancora
        self.c.salva(2026, json.dumps({**DOC, "x": 1}))
        e = self.c.elenco("2026")
        self.assertEqual((json.loads(e["json"])["x"], e["trovata"], e["anni"], [p["nome"] for p in e["pdf"]]), (1, True, ["2023", "2026"], ["EC Q1 2026.pdf"]))
        self.assertEqual(json.loads((self.d / "2026.json").read_text())["x"], 9)
        self.assertEqual(os.listdir(self.c.dir), ["2026.json"])
        self.c.salva(2026, None)
        self.assertIsNone(self.c.elenco("2026")["json"])
        self.c.salva(2026, None)  # già tolto

    def test_dati_iniziali(self):
        s = Path(self.t.name) / "dati-iniziali"
        self.c.semina(str(s))  # niente cartella: si parte vuoti
        self.assertFalse(os.path.exists(self.c.dir))
        s.mkdir()
        (s / "2025.json").write_text(json.dumps({**DOC, "anno": 2025}), encoding="utf-8")
        (s / "2026.json").write_text(json.dumps({**DOC, "x": "è"}), encoding="utf-8")
        (s / "Prova_V3.json").write_text(json.dumps({"$schema": "schema.json", "nome": "Prova", "titoli": []}), encoding="utf-8")
        self.assertEqual(conti_pc.dati_iniziali(str(s))[0], {"Prova_V3.json": {"nome": "Prova", "titoli": []}})
        self.c.semina(str(s))
        self.assertEqual((sorted(self.c.anni()["anni"]), json.loads(self.c.elenco("2026")["json"])["x"]), (["2025", "2026"], "è"))
        self.c.salva(2026, json.dumps({**DOC, "x": 2}))
        self.c.salva(2025, None)
        self.c.semina(str(s))  # dopo la prima volta non si toccano
        self.assertEqual({a: json.loads(t)["x"] for a, t in self.c.anni()["anni"].items()}, {"2026": 2})
        (s / "altro.json").write_text("{}", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "altro.json"):
            conti_pc.dati_iniziali(str(s))

    def test_non_salva_altro(self):
        for anno, testo in (("../x", "{}"), ("2026", "non json"), ("2026", json.dumps({**DOC, "anno": 2025})), ("2026", 5)):
            with self.subTest(testo=testo), self.assertRaises(ValueError):
                self.c.salva(anno, testo)
        self.assertFalse(os.path.exists(self.c.dir))

    def test_tutti_gli_anni(self):
        self.assertEqual(self.c.anni(), {"anni": {}, "posta": None})
        for a in (2024, 2025):
            self.c.salva(a, json.dumps({**DOC, "anno": a}))
        (self.d / "email-ing.json").write_text("email", encoding="utf-8")
        r = self.c.anni()
        self.assertEqual((r["posta"], sorted(r["anni"]), json.loads(r["anni"]["2024"])["anno"]), ("email", ["2024", "2025"], 2024))
        self.pf.dir = str(self.d / "sparita")  # senza la cartella i conti restano
        self.assertEqual(sorted(self.c.anni()["anni"]), ["2024", "2025"])
        self.assertIsNotNone(self.c.elenco("2025")["json"])
        self.assertIn("avviso", self.c.elenco("2025"))

    def test_drive_online(self):
        self.pf.remoto = ("https://script", "k")
        self.c.salva("2026", json.dumps(DOC))
        self.c.chiama = lambda b, k, corpo=None: {"files": [{"name": "2026.json", "text": "altro", "mtime": 9}, {"name": "email-ing.json", "text": "vecchia", "mtime": 1}, {"name": "email-ing.json", "text": "email", "mtime": 2}]}
        e = self.c.elenco("2026")
        self.assertEqual((json.loads(e["json"]), e["anni"], e["pdf"]), (DOC, ["2026"], []))
        self.assertEqual(self.c.anni()["posta"], "email")

        def giu(*a):
            raise RuntimeError("Non riesco a raggiungere Google Drive")
        self.c.chiama = giu
        r = self.c.anni()
        self.assertEqual((list(r["anni"]), "posta" in r, "avviso" in r), (["2026"], False, True))

    def test_gemini_e_chiave(self):
        (self.d / "2026").mkdir()
        (self.d / "2026" / "a.pdf").write_bytes(b"ciao")
        with self.assertRaises(ValueError):
            self.c.gemini({}, "2026", "a.pdf")
        self.assertTrue(self.c.imposta_chiave("k" * 30))
        visto = {}

        def finta(r, timeout):
            visto.update(corpo=json.loads(r.data), chiave=r.headers["X-goog-api-key"])
            raise urllib.error.HTTPError(r.full_url, 429, "", {}, __import__("io").BytesIO(b"{}"))
        with patch.object(urllib.request, "urlopen", finta):
            self.assertEqual(self.c.gemini({"input": [{"data": "@PDF"}]}, "2026", "a.pdf"), {"status": 429, "corpo": "{}"})
        self.assertEqual((visto["corpo"]["input"][0]["data"], visto["chiave"]), ("Y2lhbw==", "k" * 30))
        with self.assertRaises(ValueError):
            self.c.gemini({"input": "@PDF"}, "2026", "../../a.pdf")
        self.assertFalse(self.c.imposta_chiave(togli=True))

    def test_server(self):
        base = str(Path(__file__).resolve().parents[1])
        pf = app.Portafogli(base, os.path.join(self.t.name, "ultimo.json"), dati=self.t.name)
        pf.dir = str(self.d)
        (self.d / "2026.json").write_text(json.dumps(DOC), encoding="utf-8")
        vuota = patch.object(conti_pc, "INIZIALI", "dati-iniziali-assenti")  # non i dati veri di chi ha la cartella «dati-iniziali»
        vuota.start()
        self.addCleanup(vuota.stop)
        for porta in range(18800, 18850):
            try:
                srv = app.crea_server(None, porta, pf)
                break
            except OSError:
                continue
        self.addCleanup(srv.server_close)
        self.addCleanup(srv.shutdown)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        prendi = lambda p, corpo=None, **h: urllib.request.urlopen(urllib.request.Request(f"http://127.0.0.1:{porta}{p}", data=None if corpo is None else json.dumps(corpo).encode(), headers=h))
        with prendi("/") as r:
            self.assertTrue(r.url.endswith("/conti.html"))
            self.assertIn(b"conti.js", r.read())
        with prendi("/conti.js") as r:
            self.assertIn("javascript", r.headers["Content-Type"])
        with prendi("/api/conti?anno=2026") as r:
            self.assertIsNone(json.load(r)["json"])
        with prendi("/api/conti/anni") as r:
            self.assertIn("anni", json.load(r))
        with prendi("/api/conti/script") as r:
            s = json.load(r)
            self.assertIn("function installa()", s["codice"])
            self.assertIn("gmail.readonly", s["permessi"])
        with prendi("/api/conti/salva", {"anno": 2026, "testo": json.dumps({**DOC, "y": 2})}) as r:
            self.assertEqual(json.load(r), {"ok": True})
        with prendi("/api/conti?anno=2026") as r:
            self.assertEqual(json.loads(json.load(r)["json"])["y"], 2)
        self.assertNotIn("y", json.loads((self.d / "2026.json").read_text()))
        self.assertEqual(pf.elenco(), [])  # 2026.json non è un portafoglio
        with self.assertRaises(urllib.error.HTTPError) as e:
            prendi("/api/conti/salva", {"anno": 2026}, Origin="http://altrove.example")
        self.assertEqual(e.exception.code, 403)
        e.exception.close()


if __name__ == "__main__":
    unittest.main()

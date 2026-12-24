import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import avvia_myMoney as app
import widget
import fonti


class PortafoglioTest(unittest.TestCase):
    def test_widget_periodi_brevi(self):
        date = ["2026-03-20", "2026-03-23", "2026-03-25", "2026-03-27", "2026-03-30"]
        valori = [100, 101, 102, 103, 104]
        capitale = [100] * len(date)
        for periodo, inizio in (("1d", 3), ("1w", 1), ("1m", 0)):
            with self.subTest(periodo=periodo):
                self.assertEqual(widget.periodo_serie(date, valori, capitale, periodo),
                                 (date[inizio:], valori[inizio:], capitale[inizio:]))

    def test_widget_quotazione_invariata_con_movimenti(self):
        isin = "IE00B4L5Y983"
        doc = dict(funds=[dict(isin=isin, s="A")], dates=["2026-03-02", "2026-03-03"],
                   px={"A": [100, 100]})
        acquisto = dict(isin=isin, data="2026-02-02", tipo="acquisto", quote=10, prezzo=100)
        for tipo, valore in (("acquisto", 2000), ("vendita", 0)):
            with self.subTest(tipo=tipo):
                operazione = dict(acquisto, tipo=tipo, data="2026-03-03")
                w = widget.dati_widget(doc, dict(transazioni=[acquisto, operazione]))
                self.assertEqual(w["day"], 0)
                self.assertEqual(w["val"], valore)

    def test_salva_sei_quote_uguali(self):
        isin = ["IE00B4L5Y983", "IE00B14X4Q57", "IE00B8GKDB10",
                "IE00B2NPKV68", "IE00B53QDK08", "IE00BJ0KDQ92"]
        fondi = [dict(s=str(i), isin=x) for i, x in enumerate(isin)]
        pesi = {f["s"]: 1/6 for f in fondi}
        with tempfile.TemporaryDirectory() as d:
            pf = app.Portafogli(str(Path(__file__).resolve().parents[1]), str(Path(d) / "ultimo.json"))
            pf.dir = d
            pf._scrivi("Demo_V1.json", dict(nome="Demo", versione="V1", descrizione="Test",
                                          valore=10000, titoli=[dict(isin=x) for x in isin]))
            with patch.object(pf, "costruisci", return_value={"funds": fondi}):
                pf.salva("Demo_V1.json", "Demo", "V2", "Test", pesi)
                self.assertEqual(len(pf.definizione("Demo_V2.json")["titoli"]), 6)
                with self.assertRaises(ValueError):
                    pf.salva("Demo_V1.json", "Demo", "V3", "Test", {**pesi, "0": float("nan")})

    def test_widget_chiusura_e_primo_acquisto(self):
        isin = "IE00B4L5Y983"
        doc = dict(funds=[dict(isin=isin, s="A")], dates=["2026-03-02", "2026-03-03"],
                   px={"A": [100, 110]})
        acq = dict(isin=isin, data="2026-03-02", tipo="acquisto", quote=10, prezzo=100)
        ultimo = dict(acq, data="2026-03-03", prezzo=110)
        w = widget.dati_widget(doc, dict(transazioni=[ultimo]))
        self.assertEqual((w["day"], w["ds"]), (0, ["2026-03-03"]))
        for q in (9,10):
            w = widget.dati_widget(doc, dict(transazioni=[acq, dict(ultimo, tipo="vendita", quote=q)]))
            self.assertEqual((w["val"], w["real"], w["acq"]), ((10-q)*110, 10*q, 1000))
            self.assertAlmostEqual(w["day"], 0.1)
        self.assertAlmostEqual(widget.rendimento_periodo([1000,2000,1100],[1000,2000,1000]), .05)

    def test_widget_investito_come_app(self):
        # investito = costo delle quote che hai (16.077 € nell'app), non acquisti meno incassi delle vendite
        isin = "IE00B4L5Y983"
        doc = dict(funds=[dict(isin=isin, s="A")], dates=["2026-03-02", "2026-03-03", "2026-03-04"],
                   px={"A": [100, 120, 130]})
        acq = dict(isin=isin, data="2026-03-02", tipo="acquisto", quote=10, prezzo=100)
        ven = dict(isin=isin, data="2026-03-03", tipo="vendita", quote=5, prezzo=120)
        w = widget.dati_widget(doc, dict(transazioni=[acq, ven]))
        self.assertAlmostEqual(w["cost"], 500)
        roi, profit = widget.rendita_investito(w)
        self.assertAlmostEqual(profit, 5 * 130 - 500)
        self.assertAlmostEqual(roi, 150 / 500)
        chiuso = widget.dati_widget(doc, dict(transazioni=[acq, dict(ven, quote=10)]))
        self.assertIsNone(widget.rendita_investito(chiuso))

    def test_prezzi_e_stacchi_distinti(self):
        isin = "IE00B4L5Y983"
        f = dict(isin=isin, s="A", q0=10)
        d1, d2 = "2026-03-02", "2026-03-03"
        dati = dict(series=[dict(date=d1, value=dict(raw=100)), dict(date=d2, value=dict(raw=98))],
                    features={"DIVIDENDS":[dict(date=d2,value=dict(raw=2))]})
        with patch.object(fonti, "scarica", return_value=dati):
            self.assertEqual(fonti.serie(isin, fondo=f),[(d1,100),(d2,98)])
        self.assertEqual(f["dividendi"],[[d2,2]])
        doc = dict(funds=[f], dates=[d1,d2], px={"A":[100,98]})
        acq = dict(isin=isin, data=d1, tipo="acquisto", quote=10, prezzo=100)
        for t, div in (([acq],20),([dict(acq,pianificata="Y")],0),([dict(acq,data=d2,prezzo=98)],0)):
            w = widget.dati_widget(doc,dict(transazioni=t))
            self.assertEqual((w["val"],w["proventi"],w["day"]),(980,div,0))

    def test_apre_la_versione_piu_recente(self):
        def pf(nome, n):
            return {"nome": nome, "versione": f"V{n}", "valore": 100, "titoli": [{"isin": "IE00B5SSQT16"}]}
        with tempfile.TemporaryDirectory() as d:
            cart = os.path.join(d, "pf")
            os.makedirs(cart)
            def metti(nome, n, **altro):
                with open(os.path.join(cart, f"{nome}_V{n}.json"), "w", encoding="utf-8") as fh:
                    json.dump({**pf(nome, n), **altro}, fh)
            metti("Roberto", 1)
            metti("Alessandra", 12)
            p = app.Portafogli(d, os.path.join(d, "ultimo.json"), dati=d)
            p.dir = cart
            p.segna("Roberto_V1.json")
            self.assertEqual(p.ultimo(), "Roberto_V1.json")
            metti("Roberto", 9)
            metti("Roberto", 10)
            self.assertEqual(p.ultimo(), "Roberto_V10.json")
            self.assertEqual([i["file"] for i in app.versioni_recenti(p.elenco())], ["Alessandra_V12.json", "Roberto_V10.json"])
            os.remove(os.path.join(cart, "Roberto_V1.json"))  # quella aperta non c'è più: resta lo stesso portafoglio
            self.assertEqual(p.ultimo(), "Roberto_V10.json")
            self.assertEqual(p.versione_recente("Roberto_V1.json"), "Roberto_V10.json")
            prima = p.info("Roberto_V10.json")["firma"]
            metti("Roberto", 10, descrizione="altra")
            self.assertNotEqual(p.info("Roberto_V10.json")["firma"], prima)

    def test_gettex_in_comune_tra_pagina_e_widget(self):
        isin, d1, d2 = "IE00B4L5Y983", "2026-03-02", "2026-03-03"
        with tempfile.TemporaryDirectory() as dati:
            pz = app.Prezzi({"A": dict(isin=isin, p0=100)}, d1, str(Path(dati) / "prezzi.json"))
            pz.dati.update(at="2026-03-03T10:00:00Z", prezzi={"A": dict(p=100, d=d2)},
                           live={"A": dict(p=101, t="", d=d2, at=app._secondi("2026-03-03T10:00:00Z") - 1)})
            # nessuna quotazione in comune: la pagina vede le sue
            self.assertEqual(pz.leggi()["live"]["A"]["p"], 101)
            # il widget scarica dopo: la pagina vede il suo prezzo e «at» avanza
            dopo = app._secondi("2026-03-03T10:05:00Z")
            app.salva_gettex_comune(dati, {isin: dict(p=102, bid=101.9, ask=102.1, t="", d=d2)}, dopo)
            d = pz.leggi()
            self.assertEqual((d["live"]["A"]["p"], d["at"]), (102, "2026-03-03T10:05:00Z"))
            # una quotazione più vecchia non sostituisce quella in comune
            app.salva_gettex_comune(dati, {isin: dict(p=99, t="", d=d2)}, dopo - 60)
            self.assertEqual(app.gettex_comune(dati)[isin]["p"], 102)
            # il widget calcola con le stesse quotazioni in comune
            doc = dict(meta={}, funds=[dict(isin=isin, s="A", q0=10)], dates=[d1, d2], px={"A": [100, 100]})
            acq = dict(isin=isin, data=d1, tipo="acquisto", quote=10, prezzo=100)
            w, at, conlive = widget.Widget._calcola(doc, dict(transazioni=[acq]), {isin}, app.gettex_comune(dati))
            self.assertEqual((w["val"], at, conlive), (1020, dopo, True))
            self.assertEqual(doc["px"]["A"][-1], 100)  # il documento di base resta com'era

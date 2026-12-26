"""conti_pc: i conti personali sul PC, per conti.html. Fa le stesse cose di MyMoneyContiPlugin.java nell'app Android (stesse risposte):
- tiene i conti dentro myMoney, un file per anno (conti/2026.json nella cartella dei dati dell'utente): entrano caricandoli dalla pagina, escono scaricandoli;
- elenca i PDF degli estratti conto, nella sottocartella «2026» della cartella dei portafogli;
- legge da quella cartella «email-ing.json», le email di ING raccolte da drive/mymoney_email.gs, per i movimenti stimati;
- custodisce la chiave di Gemini nella cartella dell'utente (su Windows cifrata con il profilo dell'utente) e non la dà mai alla pagina;
- fa la chiamata a Gemini per leggere un PDF, inserendo qui il contenuto del file al posto di "@PDF".
Con la cartella su Google Drive online (script di Google) si leggono le email ma non i PDF: lo script non li vede.
Se la cartella non risponde i conti ci sono lo stesso: la risposta porta «avviso»."""
import base64
import json
import os
import re
import shutil
import urllib.error
import urllib.request

GEMINI = "https://generativelanguage.googleapis.com/v1beta/interactions"
ANNO = re.compile(r"[0-9]{4}")
ANNO_JSON = re.compile(r"([0-9]{4})\.json")
EMAIL = "email-ing.json"
INIZIALI = "dati-iniziali"  # cartella fuori da git con i propri file (2026.json, Nome_V1.json…): il programma costruito da lì parte con quei dati
FILE_PF = re.compile(r"[A-Za-z0-9]{1,30}_V[0-9]{1,3}\.json")
MAX_PDF = 50 * 1024 * 1024
MAX_JSON = 20 * 1024 * 1024


def dati_iniziali(cartella):
    """I file della cartella dei dati iniziali: ({nome_Vn.json: portafoglio}, {anno: conti}); vuoti se la cartella non c'è. ValueError se un file non è un portafoglio né i conti di un anno."""
    pf, conti = {}, {}
    for n in sorted(os.listdir(cartella)) if os.path.isdir(cartella) else []:
        if not n.lower().endswith(".json"):
            continue
        try:
            with open(os.path.join(cartella, n), encoding="utf-8-sig") as fh:
                d = json.load(fh)
        except ValueError:
            raise ValueError(f"{n}: non è un JSON valido.")
        a = ANNO_JSON.fullmatch(n)
        if a and isinstance(d, dict) and str(d.get("anno")) == a[1] and isinstance(d.get("movimenti"), list) and isinstance(d.get("estratti"), list):
            conti[a[1]] = d
        elif FILE_PF.fullmatch(n) and isinstance(d, dict) and isinstance(d.get("titoli"), list):
            d.pop("$schema", None)
            pf[n] = d
        else:
            raise ValueError(f"{n}: non è un portafoglio (nome_V1.json) né il file dei conti di un anno (2026.json).")
    return pf, conti


def _cifra(dati, avanti):
    """Windows: cifra o decifra con la chiave del profilo dell'utente (DPAPI): il file copiato altrove non si legge."""
    import ctypes
    from ctypes import wintypes

    class Blob(ctypes.Structure):
        _fields_ = [("n", wintypes.DWORD), ("p", ctypes.POINTER(ctypes.c_char))]

    dentro, fuori = Blob(len(dati), ctypes.create_string_buffer(dati, len(dati))), Blob()
    f = ctypes.windll.crypt32.CryptProtectData if avanti else ctypes.windll.crypt32.CryptUnprotectData
    if not f(ctypes.byref(dentro), None, None, None, None, 1, ctypes.byref(fuori)):  # 1: senza finestre
        raise OSError("la chiave non si può cifrare o leggere con questo utente di Windows")
    try:
        return ctypes.string_at(fuori.p, fuori.n)
    finally:
        ctypes.windll.kernel32.LocalFree(ctypes.cast(fuori.p, ctypes.c_void_p))


class Conti:
    """portafogli: chi conosce la cartella scelta (dir) e quella online (remoto); chiama(base, chiave, corpo): la chiamata allo script di Google Drive."""

    def __init__(self, portafogli, dati, chiama):
        self.pf, self.file_chiave, self.chiama, self.dir = portafogli, os.path.join(dati, "gemini.key"), chiama, os.path.join(dati, "conti")

    def semina(self, cartella):
        """La prima volta, quando dentro myMoney non c'è ancora nessun conto, mette quelli dei dati iniziali. Dopo non li guarda più: cambiano solo caricandoli dalla pagina."""
        if os.path.isdir(self.dir):
            return
        conti = dati_iniziali(cartella)[1]
        if not conti:
            return
        tmp = self.dir + ".tmp"  # tutti gli anni o nessuno
        shutil.rmtree(tmp, ignore_errors=True)
        os.makedirs(tmp)
        for a, d in conti.items():
            with open(os.path.join(tmp, a + ".json"), "w", encoding="utf-8", newline="\n") as fh:
                json.dump(d, fh, ensure_ascii=False)
        os.replace(tmp, self.dir)

    # ---- cartella
    @staticmethod
    def _anno(a):
        a = str(a or "")
        if not ANNO.fullmatch(a):
            raise ValueError("anno non valido")
        return a

    def _miei(self):
        """{anno: testo} dei conti tenuti dentro myMoney."""
        o = {}
        for e in sorted(os.listdir(self.dir)) if os.path.isdir(self.dir) else []:
            if ANNO_JSON.fullmatch(e):
                with open(os.path.join(self.dir, e), encoding="utf-8") as fh:
                    o[e[:4]] = fh.read()
        return o

    def _pdf(self, anno):
        d = os.path.join(self.pf.dir, anno)
        return [e for e in os.scandir(d) if e.is_file() and e.name.lower().endswith(".pdf")] if os.path.isdir(d) else []

    def elenco(self, anno):
        """L'anno dentro myMoney (json, None se non c'è) e i PDF della sua sottocartella."""
        anno, miei = self._anno(anno), self._miei()
        o = {"anno": anno, "json": miei.get(anno), "collegata": True, "cartella": "Google Drive (online)" if self.pf.remoto else self.pf.dir, "trovata": False, "pdf": [], "anni": sorted(miei), "chiave": self.chiave() is not None}
        if not self.pf.remoto:
            try:
                o["trovata"] = os.path.isdir(os.path.join(self.pf.dir, anno))
                o["pdf"] = [{"nome": e.name, "byte": e.stat().st_size, "modificato": int(e.stat().st_mtime * 1000)} for e in self._pdf(anno)]
                o["anni"] = sorted({*miei, *(e.name for e in os.scandir(self.pf.dir) if ANNO.fullmatch(e.name) and e.is_dir())})
            except OSError as e:
                o["avviso"] = f"Non riesco ad aprire la cartella: {e.strerror or e}"
        return o

    def anni(self):
        """{"anni": {anno: testo} di tutti gli anni dentro myMoney, "posta": testo di email-ing.json o None}: per il grafico degli anni e per le stime basta una richiesta sola.
        Se la cartella delle email non risponde c'è «avviso» al posto di «posta»: la pagina tiene quelle che aveva."""
        o = {"anni": self._miei(), "posta": None}
        try:
            if self.pf.remoto:
                files = sorted((f for f in self.chiama(*self.pf.remoto).get("files") or [] if isinstance(f, dict) and f.get("name") == EMAIL and isinstance(f.get("text"), str)), key=lambda f: f.get("mtime") or 0)
                o["posta"] = files[-1]["text"] if files else None  # con lo stesso nome vale il più recente
            else:
                with open(os.path.join(self.pf.dir, EMAIL), encoding="utf-8-sig") as fh:
                    o["posta"] = fh.read()
        except FileNotFoundError:
            pass
        except (OSError, ValueError, RuntimeError) as e:
            del o["posta"]
            o["avviso"] = str(e)
        return o

    def salva(self, anno, testo):
        """Riscrive l'anno dentro myMoney; con testo None lo toglie."""
        anno = self._anno(anno)
        p = os.path.join(self.dir, anno + ".json")
        if testo is None:
            if os.path.exists(p):
                os.remove(p)
            return
        j = json.loads(testo) if isinstance(testo, str) else None
        if not isinstance(j, dict) or str(j.get("anno")) != anno or not isinstance(j.get("movimenti"), list):
            raise ValueError("Il contenuto da salvare non è quello dei conti del " + anno + ".")
        os.makedirs(self.dir, exist_ok=True)
        tmp = p + ".tmp"
        try:
            with open(tmp, "w", encoding="utf-8", newline="\n") as fh:
                fh.write(testo)
            os.replace(tmp, p)  # mai un file scritto a metà
        finally:
            if os.path.exists(tmp):
                os.remove(tmp)

    # ---- chiave di Gemini
    def chiave(self):
        try:
            with open(self.file_chiave, "rb") as fh:
                b = fh.read()
            return (_cifra(b, False) if os.name == "nt" else b).decode("ascii") or None
        except (OSError, ValueError):
            return None

    def imposta_chiave(self, nuova=None, togli=False):
        if togli:
            if os.path.exists(self.file_chiave):
                os.remove(self.file_chiave)
        elif nuova is not None:
            nuova = str(nuova).strip()
            if not re.fullmatch(r"[\x21-\x7e]{20,400}", nuova):
                raise ValueError("Questa non sembra una chiave Gemini: copiala per intero da Google AI Studio.")
            b = nuova.encode("ascii")
            b = _cifra(b, True) if os.name == "nt" else b
            with open(os.open(self.file_chiave, os.O_WRONLY | os.O_CREAT | os.O_TRUNC | getattr(os, "O_BINARY", 0), 0o600), "wb") as fh:
                fh.write(b)
        return self.chiave() is not None

    # ---- Gemini
    def gemini(self, corpo, anno=None, file=None):
        """{status, corpo}: la risposta di Gemini così com'è, la interpreta conti.js."""
        chiave = self.chiave()
        if not chiave:
            raise ValueError("Manca la chiave di Gemini.")
        testo = json.dumps(corpo, ensure_ascii=False)
        if file:
            if '"@PDF"' not in testo:
                raise ValueError("richiesta non valida")
            e = next((e for e in ([] if self.pf.remoto else self._pdf(self._anno(anno))) if e.name == file), None)
            if e is None:
                raise ValueError("Il PDF non è più nella cartella.")
            if e.stat().st_size > MAX_PDF:
                raise ValueError("Il file è troppo grande (massimo 50 MB).")
            with open(e.path, "rb") as fh:
                testo = testo.replace('"@PDF"', '"' + base64.b64encode(fh.read()).decode("ascii") + '"', 1)
        r = urllib.request.Request(GEMINI, data=testo.encode("utf-8"), headers={"Content-Type": "application/json", "Api-Revision": "2026-05-20", "x-goog-api-key": chiave})
        try:
            with urllib.request.urlopen(r, timeout=600) as x:
                return {"status": x.status, "corpo": x.read().decode("utf-8", "replace")}
        except urllib.error.HTTPError as x:
            return {"status": x.code, "corpo": x.read().decode("utf-8", "replace")}
        except (urllib.error.URLError, OSError) as x:
            raise ValueError("Non riesco a contattare Gemini: controlla la connessione (" + str(getattr(x, "reason", x))[:120] + ").")

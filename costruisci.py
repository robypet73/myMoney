#!/usr/bin/env python3
"""costruisci: con un solo comando compila myMoney e crea l'installer per Windows e l'APK per Android.

  costruisci.cmd                       (doppio clic su Windows) installer + APK
  python costruisci.py                 installer + APK, versione +0.0.1 (1.0.4 -> 1.0.5)
  python costruisci.py --minor         versione +0.1.0 (1.0.5 -> 1.1.0)
  python costruisci.py --major         versione +1.0.0 (1.1.0 -> 2.0.0)
  python costruisci.py windows         solo l'installer
  python costruisci.py android         solo l'APK

La versione sta nel file VERSIONE: si aggiorna a ogni costruzione riuscita; se la costruzione non riesce torna com'era,
così rilanciando si riusa lo stesso numero. Tutto finisce in dist\\v<versione>\\:
  myMoney-Setup-<versione>.exe    installer per Windows
  myMoney-<versione>.apk          app per Android
  costruisci.log                  tutto quello che è successo (utile se qualcosa non va)

Cosa serve
- Sempre: Python 3.9 o più recente.
- Installer: Windows. PyInstaller, tzdata, pystray e Pillow si installano da soli con pip; Inno Setup 6, se manca,
  si installa da solo (winget, oppure dal sito jrsoftware.org).
- APK: Node.js 24+ e un JDK 21-27, per esempio il tuo JDK 25 in JAVA_HOME (se mancano si scaricano da soli, portatili), e l'Android SDK
  (quello di Android Studio: %LOCALAPPDATA%\\Android\\Sdk, oppure ANDROID_HOME).

Firma dell'APK: senza indicazioni si usa la chiave di debug del computer (~/.android/debug.keystore). Per una chiave
fissa: --keystore percorso\\mymoney.keystore (oppure la variabile MYMONEY_KEYSTORE).
"""
import argparse
import collections
import datetime
import glob
import hashlib
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request

import conti_pc

RADICE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(RADICE, "app-android")
BUILD = os.path.join(RADICE, "build")  # file di lavoro (PyInstaller, programmi impacchettati): si possono cancellare
FILE_VERSIONE = os.path.join(RADICE, "VERSIONE")
SU_WINDOWS = os.name == "nt"
RE_VERSIONE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")
LOG = None  # file costruisci.log nella cartella della versione


class Errore(Exception):
    pass


def scrivi(testo=""):
    print(testo, flush=True)
    if LOG:
        LOG.write(testo + "\n")
        LOG.flush()


def titolo(testo):
    scrivi(f"\n=== {testo}")


def esegui(cmd, cwd=RADICE, env=None, ingresso=None):
    """Lancia un comando mostrando l'output (e scrivendolo nel log). Errore, con le ultime righe, se non va a buon fine."""
    cmd = [str(c) for c in cmd]
    scrivi("  > " + " ".join(cmd))
    coda = collections.deque(maxlen=400)
    try:
        p = subprocess.Popen(cmd, cwd=cwd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                             stdin=subprocess.PIPE if ingresso else subprocess.DEVNULL, text=True, encoding="utf-8", errors="replace")
    except OSError as e:
        raise Errore(f"non riesco a lanciare {cmd[0]}: {e}")
    if ingresso:
        try:
            p.stdin.write(ingresso)
            p.stdin.close()
        except OSError:
            pass
    for riga in p.stdout:
        riga = riga.rstrip()
        coda.append(riga)
        scrivi("    " + riga)
    if p.wait() != 0:
        righe = [r for r in coda if r.strip()]
        i = next((n for n, r in enumerate(righe) if "What went wrong" in r), None)  # Gradle: la spiegazione dell'errore
        estratto = righe[i:i + 12] if i is not None else righe[-15:]
        raise Errore(f"«{os.path.basename(cmd[0])}» è uscito con errore {p.returncode}:\n      " + "\n      ".join(estratto))


def impronta(percorso):
    with open(percorso, "rb") as fh:
        return hashlib.sha256(fh.read()).hexdigest()


# ---------------------------------------------------------------- controlli iniziali
def controlla_sorgenti():
    """Avvisa se la copia locale non è aggiornata con GitHub o ha modifiche non salvate: l'installer impacchetta i file di questa cartella."""
    if not shutil.which("git") or not os.path.isdir(os.path.join(RADICE, ".git")):
        return
    try:
        subprocess.run(["git", "fetch", "--quiet", "origin"], cwd=RADICE, timeout=60, capture_output=True)
        stato = subprocess.run(["git", "status", "-sb", "--porcelain"], cwd=RADICE, capture_output=True, text=True).stdout.splitlines()
    except (OSError, subprocess.TimeoutExpired):
        return
    if stato and "behind" in stato[0]:
        scrivi("  ATTENZIONE: su GitHub ci sono modifiche che qui mancano (" + stato[0].strip("# ") + "). Per costruire l'ultima versione: git pull")
    modificati = [r for r in stato[1:] if r and not r.startswith("??")]
    if modificati:
        scrivi(f"  nota: {len(modificati)} file modificati e non salvati in git: entrano così come sono.")


def controlla_iniziali():
    """I dati personali che finiscono dentro il programma: li elenca, e si ferma se un file non è valido."""
    try:
        pf, conti = conti_pc.dati_iniziali(os.path.join(RADICE, conti_pc.INIZIALI))
    except (OSError, ValueError) as e:
        raise Errore(f"{conti_pc.INIZIALI}: {e}")
    if pf or conti:
        scrivi(f"  ATTENZIONE: dentro ci sono i tuoi dati ({', '.join([*pf, *(a + '.json' for a in conti)])}, dalla cartella {conti_pc.INIZIALI}): non pubblicare né l'installer né l'APK.")


# ---------------------------------------------------------------- installer Windows
def trova_iscc():
    for base in (os.environ.get("ProgramFiles(x86)"), os.environ.get("ProgramFiles"), os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs")):
        if base:
            p = os.path.join(base, "Inno Setup 6", "ISCC.exe")
            if os.path.isfile(p):
                return p
    return shutil.which("iscc") or ""


def installa_inno():
    scrivi("  Inno Setup 6 non c'è: lo installo per il tuo utente (senza amministratore)...")
    if shutil.which("winget"):
        subprocess.run(["winget", "install", "--id", "JRSoftware.InnoSetup", "-e", "--silent", "--scope", "user",
                        "--accept-package-agreements", "--accept-source-agreements"])
    if trova_iscc():
        return trova_iscc()
    try:
        exe = os.path.join(tempfile.gettempdir(), "innosetup.exe")
        urllib.request.urlretrieve("https://jrsoftware.org/download.php/is.exe", exe)
        subprocess.run([exe, "/VERYSILENT", "/CURRENTUSER", "/SUPPRESSMSGBOXES", "/NORESTART"])
    except OSError as e:
        scrivi(f"  scarico di Inno Setup non riuscito: {e}")
    return trova_iscc()


def porta_libera():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def prova_exe(exe, versione):
    """Il programma impacchettato parte e risponde con la versione giusta (su una porta libera, senza aprire il browser)."""
    porta = porta_libera()
    p = subprocess.Popen([exe, "--no-browser", "--porta", str(porta)])
    try:
        for _ in range(45):
            time.sleep(2)
            if p.poll() is not None:
                raise Errore(f"myMoney.exe si è chiuso subito (codice {p.returncode}): guarda %LOCALAPPDATA%\\myMoney\\myMoney.log")
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{porta}/api/versione", timeout=5) as r:
                    letta = r.read().decode("utf-8", "replace")
                if f'"{versione}"' not in letta:
                    raise Errore(f"myMoney.exe risponde con un'altra versione: {letta}")
                return
            except OSError:
                pass
        raise Errore("myMoney.exe non risponde dopo 90 secondi: l'eseguibile non funziona (guarda %LOCALAPPDATA%\\myMoney\\myMoney.log)")
    finally:
        p.kill()


def costruisci_windows(versione, uscita):
    titolo("Installer Windows")
    if not SU_WINDOWS:
        raise Errore("l'installer per Windows si costruisce solo su Windows.")
    scrivi("[1/4] PyInstaller e librerie")
    esegui([sys.executable, "-m", "pip", "install", "--quiet", "--disable-pip-version-check", "--upgrade", "pyinstaller", "tzdata", "pystray", "pillow"])
    scrivi("[2/4] Programmi impacchettati (build\\myMoney)")
    shutil.rmtree(os.path.join(BUILD, "myMoney"), ignore_errors=True)
    esegui([sys.executable, "-m", "PyInstaller", os.path.join("installer", "myMoney.spec"), "--noconfirm", "--clean",
            "--distpath", BUILD, "--workpath", os.path.join(BUILD, "pyinstaller")])
    cartella = os.path.join(BUILD, "myMoney")
    for f in ("myMoney.exe", "myMoney-widget.exe", os.path.join("_internal", "portafogli", "schema.json")):
        if not os.path.isfile(os.path.join(cartella, f)):
            raise Errore(f"manca {f} in build\\myMoney")
    for f in ("portafoglio.html", "conti.html", "conti.js", "VERSIONE"):  # la pagina impacchettata è proprio quella di questa cartella
        dentro = os.path.join(cartella, "_internal", f)
        if not os.path.isfile(dentro) or impronta(dentro) != impronta(os.path.join(RADICE, f)):
            raise Errore(f"{f} dentro il programma non è quello della cartella del progetto")
    scrivi("  pagine impacchettate = quelle della cartella del progetto")
    scrivi("[3/4] Prova di myMoney.exe")
    prova_exe(os.path.join(cartella, "myMoney.exe"), versione)
    scrivi(f"  myMoney.exe risponde, versione {versione}")
    scrivi("[4/4] Installer (Inno Setup)")
    iscc = trova_iscc() or installa_inno()
    if not iscc:
        raise Errore("Inno Setup 6 non installato: installalo (https://jrsoftware.org/isdl.php oppure: winget install JRSoftware.InnoSetup) e rilancia.")
    nome = f"myMoney-Setup-{versione}"
    esegui([iscc, "/Qp", f"/DVersione={versione}", f"/DSorgente={cartella}", f"/O{uscita}", f"/F{nome}", os.path.join("installer", "myMoney.iss")])
    setup = os.path.join(uscita, nome + ".exe")
    if not os.path.isfile(setup):
        raise Errore(f"Inno Setup non ha creato {setup}")
    return setup


# ---------------------------------------------------------------- APK Android
def trova_sdk():
    cand = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    home = os.path.expanduser("~")
    if SU_WINDOWS:
        cand.append(os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk"))
    cand += [os.path.join(home, "Library", "Android", "sdk"), os.path.join(home, "Android", "Sdk")]
    for c in cand:
        if c and any(os.path.isdir(os.path.join(c, d)) for d in ("platforms", "platform-tools", "cmdline-tools", "build-tools")):
            return os.path.abspath(c)
    return ""


def versione_java(java):
    try:
        r = subprocess.run([java, "-version"], capture_output=True, text=True, errors="replace")
    except OSError:
        return 0
    m = re.search(r'version "(\d+)(?:\.(\d+))?', r.stderr + r.stdout)
    if not m:
        return 0
    n = int(m.group(1))
    return int(m.group(2) or 0) if n == 1 else n


JDK_MIN, JDK_MAX = 21, 27  # Capacitor 9 (AGP 9, Gradle 9.8) compila per Java 21 e Gradle 9.8 parte con Java 21...27
JDK_PORTATILE = 25  # se non c'è un JDK adatto se ne scarica uno portatile di questa versione


def _cartelle_java(env):
    cand = [os.environ.get("MYMONEY_JDK")]
    if SU_WINDOWS:
        for base in (os.environ.get("ProgramFiles"), os.environ.get("ProgramFiles(x86)"), os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs")):
            if base:
                cand += [os.path.join(base, "Android", "Android Studio", "jbr"), os.path.join(base, "Android Studio", "jbr"),
                         os.path.join(base, "Android", "Android Studio", "jre")]
                for fornitore in ("Java", "Eclipse Adoptium", "Eclipse Foundation", "Microsoft", "Zulu", "Amazon Corretto", "BellSoft", "Semeru"):
                    cand += sorted(glob.glob(os.path.join(base, fornitore, "*")), reverse=True)
        cand += sorted(glob.glob(os.path.join(os.path.expanduser("~"), ".jdks", "*")), reverse=True)
        cand += sorted(glob.glob(os.path.join(os.path.expanduser("~"), "scoop", "apps", "*jdk*", "current")), reverse=True)
    else:
        cand += ["/Applications/Android Studio.app/Contents/jbr/Contents/Home", "/opt/android-studio/jbr", os.path.expanduser("~/android-studio/jbr")]
        cand += sorted(glob.glob("/usr/lib/jvm/*"), reverse=True) + sorted(glob.glob("/Library/Java/JavaVirtualMachines/*/Contents/Home"), reverse=True)
    cand.append(env.get("JAVA_HOME"))
    j = shutil.which("java")
    if j:
        cand.append(os.path.dirname(os.path.dirname(os.path.realpath(j))))
    cand += sorted(glob.glob(os.path.join(BUILD, "jdk", "*")), reverse=True)
    for c in cand:
        if c and os.path.isdir(os.path.join(c, "Contents", "Home")):  # JDK per macOS scompattato
            cand.append(os.path.join(c, "Contents", "Home"))
    return list(dict.fromkeys(c for c in cand if c))


def scarica_jdk():
    """JDK portatile (Eclipse Temurin, versione JDK_PORTATILE) in build\\jdk: nessuna installazione, niente amministratore."""
    import platform
    import tarfile
    import zipfile
    arch = {"amd64": "x64", "x86_64": "x64", "arm64": "aarch64", "aarch64": "aarch64"}.get(platform.machine().lower(), "x64")
    sistema = "windows" if SU_WINDOWS else ("mac" if sys.platform == "darwin" else "linux")
    url = f"https://api.adoptium.net/v3/binary/latest/{JDK_PORTATILE}/ga/{sistema}/{arch}/jdk/hotspot/normal/eclipse"
    dest = os.path.join(BUILD, "jdk")
    shutil.rmtree(dest, ignore_errors=True)
    os.makedirs(dest)
    file = os.path.join(dest, "jdk.zip" if SU_WINDOWS else "jdk.tar.gz")
    scrivi(f"  scarico un JDK {JDK_PORTATILE} portatile (Eclipse Temurin): {url}")
    urllib.request.urlretrieve(url, file)
    if SU_WINDOWS:
        with zipfile.ZipFile(file) as z:
            z.extractall(dest)
    else:
        with tarfile.open(file) as z:
            z.extractall(dest)
    os.remove(file)


def trova_java(env):
    """Il JDK per Gradle (21 o più recente): prima MYMONEY_JDK, poi JAVA_HOME (per esempio il tuo JDK 25), poi il più recente
    tra quelli installati; se non ce n'è uno adatto scarica un JDK portatile in build\\jdk. Ritorna (cartella, versione) e
    imposta JAVA_HOME solo per i comandi di questa build."""
    exe = "java.exe" if SU_WINDOWS else "java"
    preferiti = [p for p in (os.environ.get("MYMONEY_JDK"), env.get("JAVA_HOME")) if p]
    for tentativo in (1, 2):
        trovati = []
        for c in _cartelle_java(env):
            if os.path.isfile(os.path.join(c, "bin", exe)):
                trovati.append((c, versione_java(os.path.join(c, "bin", exe))))
        adatti = [t for t in trovati if JDK_MIN <= t[1] <= JDK_MAX]
        scelto = next((t for p in preferiti for t in adatti if os.path.normcase(os.path.abspath(t[0])) == os.path.normcase(os.path.abspath(p))), None)
        if not scelto and adatti:
            scelto = max(adatti, key=lambda t: t[1])
        if scelto:
            c, v = scelto
            env["JAVA_HOME"] = c
            env["PATH"] = os.path.join(c, "bin") + os.pathsep + env.get("PATH", "")
            return c, v
        if tentativo == 1:
            altri = "; ".join(f"{c} (Java {v or '?'})" for c, v in trovati)
            scrivi(f"  nessun JDK {JDK_MIN}-{JDK_MAX}" + (f" (trovati: {altri})" if altri else "") + ".")
            try:
                scarica_jdk()
            except Exception as e:
                scrivi(f"  scarico del JDK non riuscito: {e}")
                break
    return "", 0


NODE_MIN = 24  # Capacitor 9 vuole Node.js 24 o più recente


def _versione_node(node):
    try:
        v = subprocess.run([node, "--version"], capture_output=True, text=True, timeout=30).stdout.strip()
        return v, int(v.lstrip("v").split(".")[0])
    except (OSError, ValueError, subprocess.SubprocessError):
        return "", 0


def _cartelle_node():
    """Dove può stare Node.js: variabili, PATH, installazione normale, nvm-windows, fnm, Scoop, Chocolatey, e la copia portatile di build\\node."""
    home, la, ad = os.path.expanduser("~"), os.environ.get("LOCALAPPDATA", ""), os.environ.get("APPDATA", "")
    pf = [os.environ.get(v) for v in ("ProgramFiles", "ProgramFiles(x86)", "ProgramW6432")]
    c = [os.environ.get("NODE_HOME"), os.environ.get("NVM_SYMLINK"), os.environ.get("VOLTA_HOME") and os.path.join(os.environ["VOLTA_HOME"], "bin")]
    c += os.environ.get("PATH", "").split(os.pathsep)
    if SU_WINDOWS:
        c += [b and os.path.join(b, "nodejs") for b in pf] + [la and os.path.join(la, "Programs", "nodejs"), la and os.path.join(la, "Volta", "bin")]
        nvm = os.environ.get("NVM_HOME") or (ad and os.path.join(ad, "nvm"))
        if nvm:
            c += sorted(glob.glob(os.path.join(nvm, "v*")), reverse=True)
        if ad:
            c += sorted(glob.glob(os.path.join(ad, "fnm", "node-versions", "*", "installation")), reverse=True)
        c += [os.path.join(home, "scoop", "apps", "nodejs-lts", "current"), os.path.join(home, "scoop", "apps", "nodejs", "current"),
              os.path.join(os.environ.get("ChocolateyInstall", r"C:\ProgramData\chocolatey"), "bin")]
    else:
        c += ["/usr/local/bin", "/opt/homebrew/bin", "/usr/bin"] + sorted(glob.glob(os.path.join(home, ".nvm", "versions", "node", "*", "bin")), reverse=True)
    c += sorted(glob.glob(os.path.join(BUILD, "node", "*", "bin")) + glob.glob(os.path.join(BUILD, "node", "*")), reverse=True)
    visti = []
    for d in c:
        if d and d.strip('"') not in visti:
            visti.append(d.strip('"'))
    return visti


def _node_in(d):
    """node, npm e npx nella cartella d (su Windows node.exe, npm.cmd, npx.cmd), oppure None."""
    nomi = ("node.exe", "npm.cmd", "npx.cmd") if SU_WINDOWS else ("node", "npm", "npx")
    p = [os.path.join(d, n) for n in nomi]
    return p if all(os.path.isfile(x) for x in p) else None


def scarica_node():
    """Node.js LTS portatile da nodejs.org in build\\node (nessuna installazione, niente amministratore). Ritorna la cartella con node."""
    import json
    import tarfile
    import zipfile
    import platform
    with urllib.request.urlopen("https://nodejs.org/dist/index.json", timeout=60) as r:
        lts = next(v["version"] for v in json.load(r) if v.get("lts"))
    arch = {"amd64": "x64", "x86_64": "x64", "arm64": "arm64", "aarch64": "arm64"}.get(platform.machine().lower(), "x64")
    sistema = "win" if SU_WINDOWS else ("darwin" if sys.platform == "darwin" else "linux")
    nome = f"node-{lts}-{sistema}-{arch}"
    file = nome + (".zip" if SU_WINDOWS else ".tar.gz")
    dest = os.path.join(BUILD, "node")
    os.makedirs(dest, exist_ok=True)
    arch_file = os.path.join(dest, file)
    scrivi(f"  scarico Node.js {lts} portatile: https://nodejs.org/dist/{lts}/{file}")
    urllib.request.urlretrieve(f"https://nodejs.org/dist/{lts}/{file}", arch_file)
    if SU_WINDOWS:
        with zipfile.ZipFile(arch_file) as z:
            z.extractall(dest)
        cart = os.path.join(dest, nome)
    else:
        with tarfile.open(arch_file) as z:
            z.extractall(dest)
        cart = os.path.join(dest, nome, "bin")
    os.remove(arch_file)
    return cart


def trova_node(env):
    """Node.js NODE_MIN+: cerca ovunque; se non c'è (o è vecchio) ne scarica una copia portatile in build\\node.
    Ritorna (npm, npx, versione) e mette la sua cartella in testa al PATH, perché npm e Capacitor lancino lo stesso node."""
    provati = []
    for d in _cartelle_node():
        trio = _node_in(d)
        if not trio:
            continue
        v, n = _versione_node(trio[0])
        provati.append(f"{d} ({v or 'non parte'})")
        if n >= NODE_MIN:
            env["PATH"] = d + os.pathsep + env.get("PATH", "")
            scrivi(f"  Node.js {v}: {d}")
            return trio[1], trio[2], v
    scrivi(f"  Node.js {NODE_MIN}+ non trovato." + (" Trovati: " + "; ".join(provati) if provati else " Nessun node con npm e npx nel PATH né nei percorsi soliti."))
    try:
        d = scarica_node()
    except Exception as e:
        raise Errore(f"Node.js {NODE_MIN}+ non trovato e non sono riuscito a scaricarlo ({e}). Installalo da https://nodejs.org (LTS) e rilancia.")
    trio = _node_in(d)
    v, n = _versione_node(trio[0]) if trio else ("", 0)
    if n < NODE_MIN:
        raise Errore(f"il Node.js scaricato in {d} non funziona")
    env["PATH"] = d + os.pathsep + env.get("PATH", "")
    scrivi(f"  Node.js {v} portatile: {d}")
    return trio[1], trio[2], v


def accetta_licenze(sdk, env):
    """Gradle si ferma se le licenze dell'Android SDK non sono state accettate: le accetta sdkmanager, se c'è."""
    if os.path.isfile(os.path.join(sdk, "licenses", "android-sdk-license")):
        return
    nome = "sdkmanager.bat" if SU_WINDOWS else "sdkmanager"
    cand = [os.path.join(sdk, "cmdline-tools", "latest", "bin", nome)] + sorted(glob.glob(os.path.join(sdk, "cmdline-tools", "*", "bin", nome)), reverse=True)
    sm = next((c for c in cand if os.path.isfile(c)), "")
    if not sm:
        scrivi("  licenze dell'SDK non accettate e sdkmanager assente: se Gradle lo chiede, in Android Studio apri SDK Manager > SDK Tools e installa «Android SDK Command-line Tools».")
        return
    scrivi("  accetto le licenze dell'Android SDK")
    try:
        esegui([sm, "--licenses"], env=env, ingresso="y\n" * 30)
    except Errore as e:
        scrivi(f"  (sdkmanager: {e})")


def icone(main):
    """Icone dell'app da icons/icon-maskable-512.png: il disegno ridotto al 72% al centro, così la maschera di Android non lo taglia."""
    try:
        from PIL import Image
    except ImportError:
        esegui([sys.executable, "-m", "pip", "install", "--quiet", "--disable-pip-version-check", "pillow"])
        from PIL import Image
    src = Image.open(os.path.join(RADICE, "icons", "icon-maskable-512.png")).convert("RGBA")
    piccola = src.resize((round(src.width * 0.72), round(src.height * 0.72)), Image.LANCZOS)
    fg = src.copy()
    fg.alpha_composite(piccola, ((src.width - piccola.width) // 2, (src.height - piccola.height) // 2))
    for d, lato, primo_piano in (("mdpi", 48, 108), ("hdpi", 72, 162), ("xhdpi", 96, 216), ("xxhdpi", 144, 324), ("xxxhdpi", 192, 432)):
        cart = os.path.join(main, "res", f"mipmap-{d}")
        os.makedirs(cart, exist_ok=True)
        for nome in ("ic_launcher.png", "ic_launcher_round.png"):
            fg.resize((lato, lato), Image.LANCZOS).save(os.path.join(cart, nome))
        fg.resize((primo_piano, primo_piano), Image.LANCZOS).save(os.path.join(cart, "ic_launcher_foreground.png"))
    bg = os.path.join(main, "res", "values", "ic_launcher_background.xml")
    if os.path.isfile(bg):
        t = open(bg, encoding="utf-8").read()
        open(bg, "w", encoding="utf-8").write(re.sub("#FFFFFF", "#0B1F1A", t, flags=re.I))


def codice_versione(versione):
    """versionCode dell'APK dalla versione: X.Y.Z -> X*1000000 + Y*1000 + Z (1.2.3 -> 1002003), cresce a ogni nuova versione."""
    x, y, z = (int(n) for n in RE_VERSIONE.match(versione).groups())
    return x * 1000000 + y * 1000 + z


def costruisci_android(versione, uscita, keystore="", pass_keystore="android", alias="androiddebugkey", version_code=0):
    titolo("APK Android")
    env = dict(os.environ)
    npm, npx, vn = trova_node(env)
    mancano = []
    jdk, vj = trova_java(env)
    if not jdk:
        mancano.append(f"un JDK {JDK_MIN} o più recente, fino al {JDK_MAX} (per esempio Eclipse Temurin 25 da https://adoptium.net; oppure la sua cartella nella variabile MYMONEY_JDK)")
    sdk = trova_sdk()
    if not sdk:
        mancano.append("l'Android SDK (installa Android Studio e aprilo una volta, oppure imposta ANDROID_HOME)")
    if mancano:
        raise Errore("per l'APK manca: " + "; ".join(mancano) + ".")
    env["ANDROID_HOME"] = env["ANDROID_SDK_ROOT"] = sdk
    scrivi(f"  Node {vn}   JDK {vj}: {jdk}   Android SDK: {sdk}")
    accetta_licenze(sdk, env)

    scrivi("[1/5] Pagina dell'app (app-android/www)")
    esegui([sys.executable, os.path.join(APP, "prepara.py")])
    if impronta(os.path.join(RADICE, "portafoglio.html")) == impronta(os.path.join(APP, "www", "portafoglio.html")):
        raise Errore("prepara.py non ha adattato portafoglio.html per l'app")

    scrivi("[2/5] Progetto Capacitor (app-android/android, ricreato da zero)")
    shutil.rmtree(os.path.join(APP, "android"), ignore_errors=True)
    esegui([npm, "install", "--no-audit", "--no-fund"], cwd=APP, env=env)
    esegui([npx, "cap", "add", "android"], cwd=APP, env=env)
    esegui([npx, "cap", "sync", "android"], cwd=APP, env=env)

    scrivi("[3/5] Cartella, widget, icone e versione")
    android = os.path.join(APP, "android")
    main = os.path.join(android, "app", "src", "main")
    app_id = re.search(r'"appId"\s*:\s*"([^"]+)"', open(os.path.join(APP, "capacitor.config.json"), encoding="utf-8").read()).group(1)
    java_dir = os.path.join(main, "java", *app_id.split("."))
    ov = os.path.join(APP, "overlay")
    for f in os.listdir(os.path.join(ov, "java")):
        if f.endswith(".java"):
            shutil.copy(os.path.join(ov, "java", f), java_dir)
    shutil.copytree(os.path.join(ov, "res"), os.path.join(main, "res"), dirs_exist_ok=True)
    esegui([sys.executable, os.path.join(ov, "patch_manifest.py"), os.path.join(main, "AndroidManifest.xml"), os.path.join(ov, "receiver.xml"), os.path.join(ov, "permissions.xml")])
    gradle = os.path.join(android, "app", "build.gradle")
    g = open(gradle, encoding="utf-8").read()
    dip = 'dependencies {\n    implementation "androidx.documentfile:documentfile:1.0.1"\n    implementation "androidx.work:work-runtime:2.9.1"'
    g, n = re.subn(r"^dependencies \{", dip, g, count=1, flags=re.M)
    if not n:
        raise Errore("non trovo «dependencies {» in android/app/build.gradle (Capacitor è cambiato?)")
    codice = version_code or codice_versione(versione)
    g = re.sub(r"versionCode \d+", f"versionCode {codice}", g, count=1)
    g = re.sub(r'versionName "[^"]*"', f'versionName "{versione}"', g, count=1)
    open(gradle, "w", encoding="utf-8").write(g)
    icone(main)
    sdk_prop = sdk.replace("\\", "\\\\").replace(":", "\\:")
    open(os.path.join(android, "local.properties"), "w", encoding="utf-8").write(f"sdk.dir={sdk_prop}\n")
    scrivi(f"  versione {versione} (versionCode {codice})")

    scrivi("[4/5] Compilazione (Gradle: la prima volta scarica parecchio, ci vogliono alcuni minuti)")
    gradlew = os.path.join(android, "gradlew.bat" if SU_WINDOWS else "gradlew")
    if not SU_WINDOWS:
        os.chmod(gradlew, 0o755)
    cmd = [gradlew, "assembleDebug", "--no-daemon", "--console=plain", f"-Dorg.gradle.java.home={env['JAVA_HOME']}"]
    if keystore:
        if not os.path.isfile(keystore):
            raise Errore(f"keystore non trovato: {keystore}")
        cmd += [f"-Pandroid.injected.signing.store.file={os.path.abspath(keystore)}", f"-Pandroid.injected.signing.store.password={pass_keystore}",
                f"-Pandroid.injected.signing.key.alias={alias}", f"-Pandroid.injected.signing.key.password={pass_keystore}"]
        scrivi(f"  firma: chiave fissa {keystore}")
    else:
        scrivi("  firma: chiave di debug di questo computer")
    esegui(cmd, cwd=android, env=env)

    scrivi("[5/5] Copia dell'APK")
    apk = os.path.join(android, "app", "build", "outputs", "apk", "debug", "app-debug.apk")
    if not os.path.isfile(apk):
        raise Errore("Gradle non ha creato app-debug.apk")
    dest = os.path.join(uscita, f"myMoney-{versione}.apk")
    shutil.copy(apk, dest)
    return dest


# ---------------------------------------------------------------- avvio
def leggi_versione():
    try:
        v = open(FILE_VERSIONE, encoding="utf-8").read().strip().lstrip("vV")
    except OSError:
        return "1.0.0"
    if re.match(r"^\d+$", v):
        v += ".0.0"
    elif re.match(r"^\d+\.\d+$", v):
        v += ".0"
    if not RE_VERSIONE.match(v):
        sys.exit(f"il file VERSIONE contiene «{v}»: deve essere del tipo 1.2.3")
    return v


def incrementa(v, parte):
    """Nuova versione; tiene gli zeri iniziali di ogni parte (02.00.000 -> 02.00.001, 1.0.18 -> 1.0.19)."""
    a, b, c = RE_VERSIONE.match(v).groups()
    x, y, z = int(a), int(b), int(c)
    if parte == "major":
        x, y, z = x + 1, 0, 0
    elif parte == "minor":
        y, z = y + 1, 0
    else:
        z += 1
    return f"{str(x).zfill(len(a))}.{str(y).zfill(len(b))}.{str(z).zfill(len(c))}"


def scrivi_versione(v):
    with open(FILE_VERSIONE, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(v + "\n")


def main():
    global LOG
    try:
        sys.stdout.reconfigure(errors="replace")
    except Exception:
        pass
    ap = argparse.ArgumentParser(prog="costruisci", description="Crea l'installer per Windows e l'APK per Android in dist\\v<versione>.")
    ap.add_argument("cosa", nargs="?", choices=["tutto", "windows", "android"], default="tutto",
                    help="tutto (predefinito: installer se sei su Windows, più l'APK), windows o android")
    salto = ap.add_mutually_exclusive_group()
    salto.add_argument("--minor", dest="parte", action="store_const", const="minor", help="versione +0.1.0 (predefinito: +0.0.1)")
    salto.add_argument("--major", dest="parte", action="store_const", const="major", help="versione +1.0.0 (predefinito: +0.0.1)")
    ap.add_argument("--keystore", default=os.environ.get("MYMONEY_KEYSTORE", ""), help="keystore per firmare l'APK con una chiave fissa")
    ap.add_argument("--password-keystore", default=os.environ.get("MYMONEY_KEYSTORE_PASS", "android"), help="password del keystore e della chiave (predefinita: android)")
    ap.add_argument("--alias", default=os.environ.get("MYMONEY_KEYSTORE_ALIAS", "androiddebugkey"), help="alias della chiave (predefinito: androiddebugkey)")
    ap.add_argument("--version-code", type=int, default=0, help="versionCode dell'APK (predefinito: dalla versione, 1.2.3 -> 1002003)")
    a = ap.parse_args()
    if sys.version_info < (3, 9):
        sys.exit("Serve Python 3.9 o più recente.")

    precedente = leggi_versione()
    versione = incrementa(precedente, a.parte or "patch")
    scrivi_versione(versione)  # serve già adesso: va dentro l'installer
    ok = False
    try:
        ok = costruisci(a, precedente, versione)
    finally:
        if not ok:
            scrivi_versione(precedente)
    sys.exit(0 if ok else 1)


def costruisci(a, precedente, versione):
    global LOG
    uscita = os.path.join(RADICE, "dist", "v" + versione)
    shutil.rmtree(uscita, ignore_errors=True)  # niente file di una costruzione precedente
    os.makedirs(uscita, exist_ok=True)
    LOG = open(os.path.join(uscita, "costruisci.log"), "w", encoding="utf-8")
    scrivi(f"myMoney {precedente} -> {versione}  ->  {uscita}")
    scrivi(f"  {datetime.datetime.now():%d/%m/%Y %H:%M}, Python {sys.version.split()[0]}")
    controlla_sorgenti()
    try:
        controlla_iniziali()
    except Errore as e:
        scrivi(f"ERRORE {e}")
        LOG.close()
        return False

    lavori = []
    if a.cosa in ("tutto", "windows"):
        if SU_WINDOWS or a.cosa == "windows":
            lavori.append(("Installer Windows", lambda: costruisci_windows(versione, uscita)))
        else:
            scrivi("Installer Windows: saltato, si costruisce solo su Windows.")
    if a.cosa in ("tutto", "android"):
        lavori.append(("APK Android", lambda: costruisci_android(versione, uscita, a.keystore, a.password_keystore, a.alias, a.version_code)))

    esiti = []
    for nome, fn in lavori:
        try:
            esiti.append((nome, True, fn()))
        except Errore as e:
            esiti.append((nome, False, str(e)))
        except Exception as e:  # un errore imprevisto non deve fermare l'altra costruzione né sparire senza traccia
            esiti.append((nome, False, f"errore imprevisto: {type(e).__name__}: {e}"))
    titolo("Risultato")
    for nome, ok, testo in esiti:
        scrivi(f"  {'OK    ' if ok else 'ERRORE'} {nome}: {testo}")
    scrivi(f"\nRegistro completo: {os.path.join(uscita, 'costruisci.log')}")
    ok = bool(esiti) and all(ok for _, ok, _ in esiti)
    if ok:
        scrivi(f"Versione {versione} salvata nel file VERSIONE: ricordati di fare commit (git commit -am \"Versione {versione}\").")
    else:
        scrivi(f"La costruzione non è riuscita: il file VERSIONE torna a {precedente}, al prossimo tentativo si riusa {versione}.")
    LOG.close()
    return ok


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""costruisci: con un solo comando compila myMoney e crea l'installer per Windows e l'APK per Android.

  costruisci.cmd                       (doppio clic su Windows) installer + APK
  python costruisci.py                 installer + APK con la versione scritta nel file VERSIONE
  python costruisci.py --versione 1.3.0    cambia la versione (aggiorna il file VERSIONE) e costruisce
  python costruisci.py windows         solo l'installer
  python costruisci.py android         solo l'APK

Tutto finisce in dist\\v<versione>\\ (la cartella si svuota a ogni costruzione):
  myMoney-Setup-<versione>.exe    installer per Windows
  myMoney-<versione>.apk          app per Android
  costruisci.log                  tutto quello che è successo (utile se qualcosa non va)

Cosa serve
- Sempre: Python 3.9 o più recente.
- Installer: Windows. PyInstaller, tzdata, pystray e Pillow si installano da soli con pip; Inno Setup 6, se manca,
  si installa da solo (winget, oppure dal sito jrsoftware.org).
- APK: Node.js 18+, un JDK 17 o più recente (va bene quello dentro Android Studio) e l'Android SDK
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

RADICE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(RADICE, "app-android")
BUILD = os.path.join(RADICE, "build")  # file di lavoro (PyInstaller, programmi impacchettati): si possono cancellare
FILE_VERSIONE = os.path.join(RADICE, "VERSIONE")
SU_WINDOWS = os.name == "nt"
RE_VERSIONE = re.compile(r"^\d+(\.\d+){0,3}$")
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
    for f in ("portafoglio.html", "VERSIONE"):  # la pagina impacchettata è proprio quella di questa cartella
        dentro = os.path.join(cartella, "_internal", f)
        if not os.path.isfile(dentro) or impronta(dentro) != impronta(os.path.join(RADICE, f)):
            raise Errore(f"{f} dentro il programma non è quello della cartella del progetto")
    scrivi("  portafoglio.html impacchettato = quello della cartella del progetto")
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


def trova_java(env):
    """Il JDK più adatto (17 o più recente): ritorna (cartella, versione) e imposta JAVA_HOME, che Gradle usa prima del PATH.
    Un JAVA_HOME che punta a un Java vecchio (8, 11) è la causa più comune di «APK non creato»: qui si scavalca."""
    exe = "java.exe" if SU_WINDOWS else "java"
    cand = []
    if SU_WINDOWS:
        for base in (os.environ.get("ProgramFiles"), os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs")):
            if base:
                cand += [os.path.join(base, "Android", "Android Studio", "jbr"), os.path.join(base, "Android Studio", "jbr")]
                for fornitore in ("Java", "Eclipse Adoptium", "Microsoft", "Zulu", "Amazon Corretto", "BellSoft"):
                    cand += sorted(glob.glob(os.path.join(base, fornitore, "*")), reverse=True)
        cand += sorted(glob.glob(os.path.join(os.path.expanduser("~"), ".jdks", "*")), reverse=True)
    else:
        cand += ["/Applications/Android Studio.app/Contents/jbr/Contents/Home", "/opt/android-studio/jbr", os.path.expanduser("~/android-studio/jbr")]
    cand.append(env.get("JAVA_HOME"))
    j = shutil.which("java")
    if j:
        cand.append(os.path.dirname(os.path.dirname(os.path.realpath(j))))
    scartati = []
    for c in cand:
        if c and os.path.isfile(os.path.join(c, "bin", exe)):
            v = versione_java(os.path.join(c, "bin", exe))
            if v >= 17:
                env["JAVA_HOME"] = c
                env["PATH"] = os.path.join(c, "bin") + os.pathsep + env.get("PATH", "")
                return c, v
            scartati.append(f"{c} (Java {v or '?'})")
    if scartati:
        scrivi("  Java trovati ma troppo vecchi: " + "; ".join(dict.fromkeys(scartati)))
    return "", 0


def trova_node(env):
    if SU_WINDOWS:  # Node installato ma la finestra aperta prima dell'installazione non ha il PATH aggiornato
        for base in (os.environ.get("ProgramFiles"), os.environ.get("ProgramFiles(x86)"), os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs")):
            if base and os.path.isfile(os.path.join(base, "nodejs", "node.exe")):
                env["PATH"] = env.get("PATH", "") + os.pathsep + os.path.join(base, "nodejs")
    percorso = env.get("PATH")
    node, npm, npx = (shutil.which(n, path=percorso) for n in ("node", "npm", "npx"))
    if not (node and npm and npx):
        return None
    try:
        v = subprocess.run([node, "--version"], capture_output=True, text=True).stdout.strip()
        maggiore = int(v.lstrip("v").split(".")[0])
    except (OSError, ValueError):
        return None
    return (npm, npx, v) if maggiore >= 18 else None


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


def codice_versione():
    """versionCode: numero di commit del repository (cresce a ogni modifica)."""
    try:
        r = subprocess.run(["git", "rev-list", "--count", "HEAD"], cwd=RADICE, capture_output=True, text=True)
        return max(1, int(r.stdout.strip()))
    except (OSError, ValueError):
        return 1


def costruisci_android(versione, uscita, keystore="", pass_keystore="android", alias="androiddebugkey", version_code=0):
    titolo("APK Android")
    env = dict(os.environ)
    mancano = []
    node = trova_node(env)
    if not node:
        mancano.append("Node.js 18 o più recente (https://nodejs.org; dopo l'installazione apri una finestra nuova)")
    jdk, vj = trova_java(env)
    if not jdk:
        mancano.append("un JDK 17 o più recente (quello di Android Studio va bene)")
    sdk = trova_sdk()
    if not sdk:
        mancano.append("l'Android SDK (installa Android Studio e aprilo una volta, oppure imposta ANDROID_HOME)")
    if mancano:
        raise Errore("per l'APK manca: " + "; ".join(mancano) + ".")
    npm, npx, vn = node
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
    codice = version_code or codice_versione()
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
    cmd = [gradlew, "assembleDebug", "--no-daemon", "--console=plain"]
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
        v = ""
    return v if RE_VERSIONE.match(v) else "1.0.0"


def main():
    global LOG
    try:
        sys.stdout.reconfigure(errors="replace")
    except Exception:
        pass
    ap = argparse.ArgumentParser(prog="costruisci", description="Crea l'installer per Windows e l'APK per Android in dist\\v<versione>.")
    ap.add_argument("cosa", nargs="?", choices=["tutto", "windows", "android"], default="tutto",
                    help="tutto (predefinito: installer se sei su Windows, più l'APK), windows o android")
    ap.add_argument("--versione", help="nuova versione, per esempio 1.3.0 (si scrive nel file VERSIONE)")
    ap.add_argument("--keystore", default=os.environ.get("MYMONEY_KEYSTORE", ""), help="keystore per firmare l'APK con una chiave fissa")
    ap.add_argument("--password-keystore", default=os.environ.get("MYMONEY_KEYSTORE_PASS", "android"), help="password del keystore e della chiave (predefinita: android)")
    ap.add_argument("--alias", default=os.environ.get("MYMONEY_KEYSTORE_ALIAS", "androiddebugkey"), help="alias della chiave (predefinito: androiddebugkey)")
    ap.add_argument("--version-code", type=int, default=0, help="versionCode dell'APK (predefinito: numero di commit)")
    a = ap.parse_args()
    if sys.version_info < (3, 9):
        sys.exit("Serve Python 3.9 o più recente.")

    if a.versione:
        v = a.versione.strip().lstrip("vV")
        if not RE_VERSIONE.match(v):
            sys.exit(f"versione non valida: {a.versione} (esempio: 1.3.0)")
        with open(FILE_VERSIONE, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(v + "\n")
    versione = leggi_versione()
    if not os.path.isfile(FILE_VERSIONE):
        with open(FILE_VERSIONE, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(versione + "\n")

    uscita = os.path.join(RADICE, "dist", "v" + versione)
    shutil.rmtree(uscita, ignore_errors=True)  # niente file di una costruzione precedente
    os.makedirs(uscita, exist_ok=True)
    LOG = open(os.path.join(uscita, "costruisci.log"), "w", encoding="utf-8")
    scrivi(f"myMoney {versione}  ->  {uscita}")
    scrivi(f"  {datetime.datetime.now():%d/%m/%Y %H:%M}, Python {sys.version.split()[0]}")
    controlla_sorgenti()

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
    LOG.close()
    sys.exit(0 if esiti and all(ok for _, ok, _ in esiti) else 1)


if __name__ == "__main__":
    main()

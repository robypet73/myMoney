#!/usr/bin/env python3
"""costruisci: con un solo comando crea l'installer per Windows e l'APK per Android, sul tuo computer (senza GitHub).

  python costruisci.py             installer Windows + APK (l'installer solo se sei su Windows)
  python costruisci.py windows     solo l'installer   -> dist-installer/myMoney-Setup.exe
  python costruisci.py android     solo l'APK         -> dist-android/myMoney-Portafogli.apk

Su Windows basta il doppio clic su installer\\costruisci-installer.cmd (fa lo stesso).

Cosa serve
- Sempre: Python 3.9 o più recente.
- Installer Windows: solo Windows. PyInstaller, tzdata, pystray e Pillow si installano da soli con pip;
  Inno Setup 6, se manca, si installa da solo (winget, oppure dal sito jrsoftware.org).
- APK Android (Windows, macOS o Linux): Node.js 18+, un JDK 17 o 21 (va bene quello dentro Android Studio)
  e l'Android SDK (quello di Android Studio: %LOCALAPPDATA%\\Android\\Sdk su Windows, oppure ANDROID_HOME).
  Pillow serve per le icone e si installa da solo.

Firma dell'APK: senza indicazioni si usa la chiave di debug del computer (~/.android/debug.keystore), diversa da quella
dell'APK di GitHub: per installare l'una sopra l'altra va prima disinstallata l'app. Per usare la stessa chiave fissa del
segreto MYMONEY_KEYSTORE_B64 di GitHub: --keystore percorso\\mymoney.keystore (oppure la variabile MYMONEY_KEYSTORE).

Fa gli stessi passi di .github/workflows/windows.yml e .github/workflows/android.yml (che restano come sono).
"""
import argparse
import datetime
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request

RADICE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(RADICE, "app-android")
SU_WINDOWS = os.name == "nt"
OUT_WIN = os.path.join(RADICE, "dist-installer", "myMoney-Setup.exe")
OUT_APK = os.path.join(RADICE, "dist-android", "myMoney-Portafogli.apk")


class Errore(Exception):
    pass


def titolo(testo):
    print(f"\n=== {testo}", flush=True)


def esegui(cmd, cwd=RADICE, **kw):
    """Lancia un comando mostrando l'output; Errore se non va a buon fine."""
    print("  >", " ".join(str(c) for c in cmd), flush=True)
    try:
        r = subprocess.run([str(c) for c in cmd], cwd=cwd, **kw)
    except FileNotFoundError:
        raise Errore(f"comando non trovato: {cmd[0]}")
    if r.returncode != 0:
        raise Errore(f"il comando è uscito con errore {r.returncode}: {' '.join(str(c) for c in cmd)}")
    return r


# ---------------------------------------------------------------- installer Windows
def trova_iscc():
    for base in (os.environ.get("ProgramFiles(x86)"), os.environ.get("ProgramFiles"), os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs")):
        if base:
            p = os.path.join(base, "Inno Setup 6", "ISCC.exe")
            if os.path.isfile(p):
                return p
    return shutil.which("iscc") or ""


def installa_inno():
    print("  Inno Setup 6 non c'è: lo installo per il tuo utente (senza amministratore)...", flush=True)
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
        print(f"  scarico di Inno Setup non riuscito: {e}")
    return trova_iscc()


def prova_exe(exe, porta=8899):
    """Il programma impacchettato parte e risponde su /api/fineco (come nel workflow di GitHub)."""
    p = subprocess.Popen([exe, "--no-browser", "--porta", str(porta)])
    try:
        for _ in range(30):
            time.sleep(2)
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{porta}/api/fineco", timeout=5) as r:
                    if r.status == 200:
                        return
            except OSError:
                pass
        raise Errore("myMoney.exe non risponde: l'eseguibile non funziona")
    finally:
        p.kill()


def costruisci_windows():
    titolo("Installer Windows")
    if not SU_WINDOWS:
        raise Errore("l'installer per Windows si costruisce solo su Windows (PyInstaller crea eseguibili del sistema su cui gira).")
    print("[1/4] PyInstaller e librerie", flush=True)
    esegui([sys.executable, "-m", "pip", "install", "--quiet", "--upgrade", "pyinstaller", "tzdata", "pystray", "pillow"])
    print("[2/4] Programmi (dist\\myMoney)", flush=True)
    esegui([sys.executable, "-m", "PyInstaller", os.path.join("installer", "myMoney.spec"), "--noconfirm", "--distpath", "dist", "--workpath", "build-pyi"])
    cartella = os.path.join(RADICE, "dist", "myMoney")
    for f in ("myMoney.exe", "myMoney-widget.exe", os.path.join("_internal", "portafoglio.html"), os.path.join("_internal", "portafogli", "schema.json")):
        if not os.path.isfile(os.path.join(cartella, f)):
            raise Errore(f"manca {f} in dist\\myMoney")
    print("[3/4] Prova di myMoney.exe", flush=True)
    prova_exe(os.path.join(cartella, "myMoney.exe"))
    print("  myMoney.exe risponde")
    print("[4/4] Installer (Inno Setup)", flush=True)
    iscc = trova_iscc() or installa_inno()
    if not iscc:
        raise Errore("Inno Setup 6 non installato: i programmi sono pronti in dist\\myMoney (usabili così). Installa Inno Setup "
                     "(https://jrsoftware.org/isdl.php oppure: winget install JRSoftware.InnoSetup) e rilancia.")
    oggi = datetime.date.today()
    esegui([iscc, f"/DVersione={oggi.year}.{oggi.month}.{oggi.day}", os.path.join("installer", "myMoney.iss")])
    if not os.path.isfile(OUT_WIN):
        raise Errore("Inno Setup non ha creato dist-installer\\myMoney-Setup.exe")
    return OUT_WIN


# ---------------------------------------------------------------- APK Android
def trova_sdk():
    cand = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    home = os.path.expanduser("~")
    if SU_WINDOWS:
        cand.append(os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk"))
    cand += [os.path.join(home, "Library", "Android", "sdk"), os.path.join(home, "Android", "Sdk")]
    for c in cand:
        if c and any(os.path.isdir(os.path.join(c, d)) for d in ("platforms", "platform-tools", "cmdline-tools")):
            return os.path.abspath(c)
    return ""


def versione_java(java):
    try:
        r = subprocess.run([java, "-version"], capture_output=True, text=True)
    except OSError:
        return 0
    m = re.search(r'version "(\d+)(?:\.(\d+))?', r.stderr + r.stdout)
    if not m:
        return 0
    n = int(m.group(1))
    return int(m.group(2) or 0) if n == 1 else n


def trova_java(env):
    """JDK 17+: JAVA_HOME, poi quello di Android Studio, poi java nel PATH. Ritorna la versione (0 se non c'è) e aggiorna env."""
    exe = "java.exe" if SU_WINDOWS else "java"
    cand = [env.get("JAVA_HOME")]
    if SU_WINDOWS:
        for base in (os.environ.get("ProgramFiles"), os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs")):
            if base:
                cand += [os.path.join(base, "Android", "Android Studio", "jbr"), os.path.join(base, "Android Studio", "jbr")]
    else:
        cand += ["/Applications/Android Studio.app/Contents/jbr/Contents/Home", "/opt/android-studio/jbr", os.path.expanduser("~/android-studio/jbr")]
    for c in cand:
        if c and os.path.isfile(os.path.join(c, "bin", exe)):
            v = versione_java(os.path.join(c, "bin", exe))
            if v >= 17:
                env["JAVA_HOME"] = c
                return v
    j = shutil.which("java")
    return versione_java(j) if j else 0


def icone(main):
    """Icone dell'app da icons/icon-maskable-512.png: il disegno ridotto al 72% al centro, così la maschera di Android non lo taglia."""
    try:
        from PIL import Image
    except ImportError:
        esegui([sys.executable, "-m", "pip", "install", "--quiet", "pillow"])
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
    """versionCode: numero di commit del repository (cresce a ogni modifica e resta sotto quello delle build di GitHub)."""
    try:
        r = subprocess.run(["git", "rev-list", "--count", "HEAD"], cwd=RADICE, capture_output=True, text=True)
        return max(1, int(r.stdout.strip()))
    except (OSError, ValueError):
        return 1


def costruisci_android(keystore="", pass_keystore="android", alias="androiddebugkey", version_code=0):
    titolo("APK Android")
    env = dict(os.environ)
    npm, npx = shutil.which("npm"), shutil.which("npx")
    mancano = []
    if not (npm and npx):
        mancano.append("Node.js 18 o più recente (https://nodejs.org)")
    if trova_java(env) < 17:
        mancano.append("un JDK 17 o 21 (quello di Android Studio va bene; oppure imposta JAVA_HOME)")
    sdk = trova_sdk()
    if not sdk:
        mancano.append("l'Android SDK (installa Android Studio, oppure imposta ANDROID_HOME)")
    if mancano:
        raise Errore("per l'APK manca: " + "; ".join(mancano) + ".")
    env["ANDROID_HOME"] = sdk
    print(f"  Android SDK: {sdk}" + (f"   JDK: {env['JAVA_HOME']}" if env.get("JAVA_HOME") else ""))

    print("[1/5] Pagina dell'app (app-android/www)", flush=True)
    esegui([sys.executable, os.path.join(APP, "prepara.py")])

    print("[2/5] Progetto Capacitor (app-android/android, ricreato da zero)", flush=True)
    shutil.rmtree(os.path.join(APP, "android"), ignore_errors=True)
    esegui([npm, "install", "--no-audit", "--no-fund"], cwd=APP, env=env)
    esegui([npx, "cap", "add", "android"], cwd=APP, env=env)
    esegui([npx, "cap", "sync", "android"], cwd=APP, env=env)

    print("[3/5] Cartella, widget, icone e versione", flush=True)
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
    nome_v = datetime.date.today().strftime("%y.%m.%d")
    g = re.sub(r"versionCode \d+", f"versionCode {codice}", g, count=1)
    g = re.sub(r'versionName "[^"]*"', f'versionName "{nome_v}"', g, count=1)
    open(gradle, "w", encoding="utf-8").write(g)
    icone(main)
    sdk_prop = sdk.replace("\\", "\\\\").replace(":", "\\:")
    open(os.path.join(android, "local.properties"), "w", encoding="utf-8").write(f"sdk.dir={sdk_prop}\n")
    print(f"  versione {nome_v} (versionCode {codice})")

    print("[4/5] Compilazione (Gradle: la prima volta scarica parecchio, ci vogliono alcuni minuti)", flush=True)
    gradlew = os.path.join(android, "gradlew.bat" if SU_WINDOWS else "gradlew")
    if not SU_WINDOWS:
        os.chmod(gradlew, 0o755)
    cmd = [gradlew, "assembleDebug", "--no-daemon"]
    if keystore:
        if not os.path.isfile(keystore):
            raise Errore(f"keystore non trovato: {keystore}")
        cmd += [f"-Pandroid.injected.signing.store.file={os.path.abspath(keystore)}", f"-Pandroid.injected.signing.store.password={pass_keystore}",
                f"-Pandroid.injected.signing.key.alias={alias}", f"-Pandroid.injected.signing.key.password={pass_keystore}"]
        print("  firma: chiave fissa", keystore)
    else:
        print("  firma: chiave di debug di questo computer")
    esegui(cmd, cwd=android, env=env)

    print("[5/5] Copia dell'APK", flush=True)
    apk = os.path.join(android, "app", "build", "outputs", "apk", "debug", "app-debug.apk")
    if not os.path.isfile(apk):
        raise Errore("Gradle non ha creato app-debug.apk")
    os.makedirs(os.path.dirname(OUT_APK), exist_ok=True)
    shutil.copy(apk, OUT_APK)
    return OUT_APK


def main():
    ap = argparse.ArgumentParser(prog="costruisci", description="Crea l'installer per Windows e l'APK per Android.")
    ap.add_argument("cosa", nargs="?", choices=["tutto", "windows", "android"], default="tutto",
                    help="tutto (predefinito: installer se sei su Windows, più l'APK), windows o android")
    ap.add_argument("--keystore", default=os.environ.get("MYMONEY_KEYSTORE", ""), help="keystore per firmare l'APK con una chiave fissa")
    ap.add_argument("--password-keystore", default=os.environ.get("MYMONEY_KEYSTORE_PASS", "android"), help="password del keystore e della chiave (predefinita: android)")
    ap.add_argument("--alias", default=os.environ.get("MYMONEY_KEYSTORE_ALIAS", "androiddebugkey"), help="alias della chiave (predefinito: androiddebugkey)")
    ap.add_argument("--version-code", type=int, default=0, help="versionCode dell'APK (predefinito: numero di commit)")
    a = ap.parse_args()
    if sys.version_info < (3, 9):
        sys.exit("Serve Python 3.9 o più recente.")

    lavori = []
    if a.cosa in ("tutto", "windows"):
        if SU_WINDOWS or a.cosa == "windows":
            lavori.append(("Installer Windows", costruisci_windows))
        else:
            print("Installer Windows: saltato, si costruisce solo su Windows.")
    if a.cosa in ("tutto", "android"):
        lavori.append(("APK Android", lambda: costruisci_android(a.keystore, a.password_keystore, a.alias, a.version_code)))

    esiti = []
    for nome, fn in lavori:
        try:
            esiti.append((nome, True, fn()))
        except Errore as e:
            esiti.append((nome, False, str(e)))
    titolo("Risultato")
    for nome, ok, testo in esiti:
        print(f"  {'OK    ' if ok else 'ERRORE'} {nome}: {testo}")
    sys.exit(0 if all(ok for _, ok, _ in esiti) else 1)


if __name__ == "__main__":
    main()

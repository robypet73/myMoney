# -*- mode: python ; coding: utf-8 -*-
# PyInstaller: due programmi senza finestra nera (myMoney.exe con pagina nel browser e icona nell'area di notifica, myMoney-widget.exe) in una sola cartella.
# Lo lancia costruisci.py dalla cartella principale del progetto (risultato in build\\myMoney).
import os

radice = os.path.abspath(os.getcwd())
dati = [
    (os.path.join(radice, "portafoglio.html"), "."),
    (os.path.join(radice, "conti.html"), "."),
    (os.path.join(radice, "conti.js"), "."),
    (os.path.join(radice, "VERSIONE"), "."),
    (os.path.join(radice, "fineco_gratis.json"), "."),
    (os.path.join(radice, "portafogli", "schema.json"), "portafogli"),
    (os.path.join(radice, "drive", "mymoney_drive.gs"), "drive"),
    (os.path.join(radice, "drive", "mymoney_email.gs"), "drive"),
    (os.path.join(radice, "drive", "mymoney_email_appsscript.json"), "drive"),
    (os.path.join(radice, "icons", "myMoney.ico"), "icons"),
    (os.path.join(radice, "icons", "myMoney-256.png"), "icons"),
]
iniziali = os.path.join(radice, "dati-iniziali")  # i propri conti e portafogli, se ci sono (fuori da git)
if os.path.isdir(iniziali):
    dati += [(os.path.join(iniziali, n), "dati-iniziali") for n in sorted(os.listdir(iniziali)) if n.lower().endswith(".json")]
nascosti = ["tkinter", "tkinter.filedialog", "zoneinfo", "tzdata", "pystray", "pystray._win32", "PIL.Image"]
icona = os.path.join(radice, "icons", "myMoney.ico")

a = Analysis(
    [os.path.join(radice, "installer", "app_server.py"), os.path.join(radice, "installer", "app_widget.py")],
    pathex=[radice],
    datas=dati,
    hiddenimports=nascosti,
    excludes=["unittest", "pydoc", "test"],
)
pyz = PYZ(a.pure)

# i «runtime hook» di PyInstaller (pyi_rth_*: per esempio quello di Tkinter, che indica dove sono i dati di Tcl/Tk) vanno in entrambi i programmi:
# senza, il widget dà «Can't find a usable init.tcl»
def scripts(nome):
    return [s for s in a.scripts if s[0] == nome or s[0].startswith("pyi_rth")]


exe_app = EXE(
    pyz, scripts("app_server"), [],
    exclude_binaries=True, name="myMoney", console=False, icon=icona,
)
exe_widget = EXE(
    pyz, scripts("app_widget"), [],
    exclude_binaries=True, name="myMoney-widget", console=False, icon=icona,
)
coll = COLLECT(exe_app, exe_widget, a.binaries, a.datas, name="myMoney")

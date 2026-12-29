"""Build all prototype pages: python -X utf8 tools/build.py"""
import importlib, sys, pathlib
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
for m in ["p_home", "p_event", "p_checkout", "p_tickets", "p_organizer", "p_audit", "p_gate", "p_login", "p_index"]:
    try: importlib.import_module(m).build()
    except ModuleNotFoundError as e:
        if e.name != m: raise
        print("skip", m)

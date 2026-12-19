#!/usr/bin/env python3
"""
Gera o relatório técnico FSIAP (PDF) a partir de:
  - relatorio-fsiap.template.md  (texto + equações em LaTeX)
  - output/usfa0X/*.csv          (tabelas preenchidas automaticamente)
  - output/usfa0X/*.svg          (gráficos)

Requisitos: pandoc (equações convertidas para MathML) e Google Chrome (impressão para PDF).
Uso, a partir da raiz do repositório, depois de correr Usfa01Main, Usfa02Main e Usfa03Main:
    python3 "Relatório Técnico/fonte/build_report.py"
"""
import csv
import os
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
OUT = ROOT / "output"
PDF = HERE.parent / "Foco na Sprint 3 FSIAP.pdf"

CHROME_CANDIDATES = [
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    "google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "chrome",
]


def read_csv(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def f(value, digits):
    return f"{float(value):.{digits}f}"


def md_table(header, rows):
    lines = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    lines += ["| " + " | ".join(r) + " |" for r in rows]
    return "\n".join(lines)


def trip_table():
    rows = []
    for r in read_csv(OUT / "usfa01" / "usfa01-trip-energy.csv"):
        total = float(r["total_chemical_j"])
        dominant = {"Auxiliary (P_aux)": "Auxiliar", "Cooling (P_cold)": "Refrigeração",
                    "Traction": "Tração", "Joule losses": "Joule"}[r["dominant_component"]]
        share = {"Auxiliar": r["auxiliary_j"], "Refrigeração": r["cooling_j"],
                 "Tração": r["traction_j"], "Joule": r["joule_j"]}[dominant]
        action = "Continue" if r["action"].startswith("Continue") else "**Return to Base Station**"
        rows.append([
            r["sub_order_id"], r["robot_id"] + (" (R)" if r["refrigerated"] == "true" else ""),
            f(r["distance_m"], 0), f(r["wait_time_s"], 0),
            f(r["p_cold_w"], 1), f(r["traction_j"], 0),
            f(total / 3600.0, 1), f"{dominant} ({100 * float(share) / total:.0f} %)",
            f"{f(r['initial_soc_percent'], 0)} → {f(r['final_soc_percent'], 1)}",
            f(r["min_departure_soc_percent"], 1), action])
    return md_table(["Sub-encomenda", "Robô", "d (m)", "t_wait (s)", "P_cold (W)",
                     "E_tração (J)", "E_chem (Wh)", "Dominante", "SoC (%)",
                     "SoC mín. (%)", "Ação"], rows) + \
        ("\n\nLegenda: (R) robô refrigerado; t_mov = d / v (v = 1.0 m/s); E_chem inclui as perdas de Joule; "
         "SoC = estado de carga à partida → no regresso.")


SCENARIO_LABELS = {
    "shade_only_0_openings": "1. Paredes (sombra)",
    "shade_3_door_openings": "2. + 3 aberturas de porta",
    "50pct_skylight_3_openings": "3. + 50 % sob clarabóia",
    "50pct_skylight_3_openings_10kg_products": "4. + 10 kg de produtos (referência)",
    "100pct_skylight_3_openings_10kg_products": "5. 100 % sob clarabóia + portas + produtos",
}


def scenario_table():
    data = {}
    for r in read_csv(OUT / "usfa02" / "usfa02-thermal-cooling-results.csv"):
        data.setdefault(r["scenario"], {})["load"] = r["avg_thermal_load_w"]
        data[r["scenario"]][r["technology"]] = r["cooling_electrical_power_p_cold_w"]
    rows = [[SCENARIO_LABELS.get(k, k), f(v["load"], 2), f(v["Peltier"], 2), f(v["Compressor"], 2)]
            for k, v in data.items()]
    return md_table(["Cenário", "Carga térmica média (W)", "P_cold Peltier (W)", "P_cold compressor (W)"], rows)


def failure_table():
    seen = {}
    for r in read_csv(OUT / "usfa02" / "usfa02-thermal-cooling-results.csv"):
        seen[r["product_mass_kg"]] = r
    rows = [[f(r["product_mass_kg"], 0), f(r["thermal_capacity_j_per_k"], 2), f(r["time_constant_tau_s"], 1),
             f(r["time_to_tmax_8c_s"], 1), f(r["time_to_tmax_8c_min"], 1), r["action_for_1800s_remaining"]]
            for r in seen.values()]
    return md_table(["m_prod (kg)", "C (J/K)", "τ (s)", "t_max (s)", "t_max (min)",
                     "Ação se faltarem 30 min"], rows)


def real_failure_table():
    rows = [[r["sub_order_id"], r["robot_id"], f(r["time_to_delivery_s"], 0), f(r["product_mass_kg"], 0),
             f(r["time_to_tmax_s"], 0), r["action"] if r["action"] == "Continue" else f"**{r['action']}**"]
            for r in read_csv(OUT / "usfa02" / "usfa02-failure-decisions-real-trips.csv")]
    return md_table(["Sub-enc.", "Robô", "t até entrega (s)", "m_prod (kg)", "t_max (s)", "Ação"], rows)


def fleet_table():
    rows = []
    for r in read_csv(OUT / "usfa03" / "usfa03-fleet-max-safe-speed.csv"):
        if r["surface"] != "Dry":
            continue
        rows.append([r["robot_id"], "Sim" if r["refrigerated"] == "true" else "Não", f(r["robot_mass_kg"], 0),
                     f(r["load_kg"], 0), f(r["deceleration_m_s2"], 4),
                     "motores" if r["limited_by"] == "motor" else "aderência",
                     f(r["max_safe_speed_m_s"], 3), f(r["operating_speed_limit_m_s"], 2)])
    return md_table(["Robô", "Refrigerado", "m_r (kg)", "m_c (kg)", "a (m/s²)", "Limitado por",
                     "v_safe (m/s)", "v de operação (m/s)"], rows)


def gth_result():
    path = OUT / "usfa02" / "usfa02-gth-vs-model.csv"
    base = ("A comparação está implementada (`GthSensorComparator`, testada no Caso 6) e é executada "
            "pelo `Usfa02Main` sobre o registo `data/gth/gth-readings.txt` (uma resposta gth por linha, "
            "período de 10 s, mediana de 5 amostras), produzindo `output/usfa02/usfa02-gth-vs-model.csv`.")
    if not path.exists():
        return base + (" **Nesta versão ainda não foi incluído o registo de leituras do Raspberry Pi Pico**, "
                       "pelo que a comparação numérica com o modelo fica por apresentar.")
    rows = read_csv(path)
    if not rows:
        return base + " O registo existe mas não contém leituras válidas de temperatura."
    res = [float(r["residual_c"]) for r in rows]
    mean = sum(res) / len(res)
    worst = max(res, key=abs)
    return base + (f" Com {len(rows)} leituras, o desvio médio leitura − modelo é {mean:+.2f} °C e o desvio "
                   f"máximo é {worst:+.2f} °C"
                   + (" (leituras acima do modelo: há carga térmica não modelada)." if mean > 0.5 else
                      " (leituras abaixo do modelo: o modelo é conservativo)." if mean < -0.5 else
                      " (concordância dentro de ±0.5 °C)."))


def find_chrome():
    for c in CHROME_CANDIDATES:
        if os.path.isabs(c) and os.path.exists(c):
            return c
        found = shutil.which(c)
        if found:
            return found
    sys.exit("Google Chrome/Chromium não encontrado.")


def main():
    text = (HERE / "relatorio-fsiap.template.md").read_text(encoding="utf-8")
    for key, fn in {"TRIP_TABLE": trip_table, "SCENARIO_TABLE": scenario_table,
                    "FAILURE_TABLE": failure_table, "REAL_FAILURE_TABLE": real_failure_table,
                    "FLEET_TABLE": fleet_table, "GTH_RESULT": gth_result}.items():
        text = text.replace("{{" + key + "}}", fn())
    md = HERE / "relatorio-fsiap.md"
    md.write_text(text, encoding="utf-8")

    html = HERE / "relatorio-fsiap.html"
    subprocess.run(["pandoc", str(md), "-s", "--math-method=mathml", "--toc", "--toc-depth=2",
                    "-c", "relatorio.css", "--metadata", "toc-title=Índice", "-o", str(html)],
                   check=True, cwd=HERE)
    subprocess.run([find_chrome(), "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
                    "--allow-file-access-from-files", f"--print-to-pdf={PDF}", html.as_uri()],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print(f"PDF gerado: {PDF}")


if __name__ == "__main__":
    main()

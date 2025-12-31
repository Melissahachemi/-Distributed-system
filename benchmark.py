#!/usr/bin/env python3
"""
Script d'analyse statistique pour le projet de système distribué.

Ce script:
1. Lance plusieurs exécutions du système avec différents paramètres
2. Collecte les statistiques de commit ratio (c/t) depuis les logs
3. Génère des graphiques pour analyser l'impact des paramètres
4. Produit un rapport PDF avec les résultats

Usage:
    python3 benchmark.py --runs 10 --duration 30
"""

import subprocess
import re
import time
import argparse
import json
import os
import glob
from pathlib import Path
from datetime import datetime

try:
    import numpy as np
    import matplotlib.pyplot as plt
    from matplotlib.backends.backend_pdf import PdfPages
except ImportError:
    print("ERROR: Please install required packages:")
    print("pip3 install numpy matplotlib")
    exit(1)

class BenchmarkRunner:
    def __init__(self, runs=10, duration=30, output_dir="benchmark_results"):
        self.runs = runs
        self.duration = duration
        self.output_dir = Path(output_dir)
        self.output_dir.mkdir(exist_ok=True)
        self.results = []
        
    def parse_executor_log(self, log_file):
        """
        Extrait les statistiques finales d'un fichier log d'executor.
        Cherche la ligne: "Executor stopped. Statistics: Total=X, Committed=Y, Aborted=Z, Ratio=R"
        """
        try:
            with open(log_file, 'r') as f:
                content = f.read()
                
            # Pattern pour extraire les statistiques
            pattern = r"Statistics:\s*Total=(\d+),\s*Committed=(\d+),\s*Aborted=(\d+),\s*Ratio=([\d.]+)"
            matches = re.findall(pattern, content)
            
            if matches:
                # Prendre la dernière occurrence (stats finales)
                total, committed, aborted, ratio = matches[-1]
                return {
                    'total': int(total),
                    'committed': int(committed),
                    'aborted': int(aborted),
                    'ratio': float(ratio)
                }
        except Exception as e:
            print(f"Error parsing {log_file}: {e}")
        
        return None
    
    def run_test(self, num_machines, num_executors, delay, seed):
        """
        Lance un test avec les paramètres donnés.
        """
        print(f"\nRunning test: machines={num_machines}, executors={num_executors}, delay={delay}ms, seed={seed}")
        
        cmd = [
            "java", "Test",
            "--machines", str(num_machines),
            "--executors", str(num_executors),
            "--duration", str(self.duration),
            "--delay", str(delay),
            "--seed", str(seed)
        ]
        
        try:
            # Lancer le test
            result = subprocess.run(cmd, capture_output=True, text=True, timeout=self.duration + 10)
            
            # Attendre un peu pour que les logs soient écrits
            time.sleep(2)
            
            # Collecter les stats de tous les executors
            executor_logs = glob.glob("executor_*.log")
            stats = []
            
            for log_file in executor_logs:
                stat = self.parse_executor_log(log_file)
                if stat:
                    stats.append(stat)
            
            if stats:
                # Calculer la moyenne du ratio
                avg_ratio = sum(s['ratio'] for s in stats) / len(stats)
                total_transactions = sum(s['total'] for s in stats)
                total_committed = sum(s['committed'] for s in stats)
                
                return {
                    'machines': num_machines,
                    'executors': num_executors,
                    'delay': delay,
                    'seed': seed,
                    'avg_ratio': avg_ratio,
                    'total_transactions': total_transactions,
                    'total_committed': total_committed,
                    'executor_stats': stats
                }
            
        except subprocess.TimeoutExpired:
            print(f"Test timed out!")
        except Exception as e:
            print(f"Error running test: {e}")
        
        return None
    
    def clean_logs(self):
        """Supprime les anciens fichiers de log."""
        for pattern in ["executor_*.log", "machine_*.log", "test_*.log"]:
            for f in glob.glob(pattern):
                try:
                    os.remove(f)
                except:
                    pass
    
    def run_scenario(self, scenario_name, params_list):
        """
        Lance une série de tests pour un scénario donné.
        """
        print(f"\n{'='*60}")
        print(f"Running scenario: {scenario_name}")
        print(f"{'='*60}")
        
        scenario_results = []
        
        for params in params_list:
            run_results = []
            
            for run in range(self.runs):
                print(f"\n--- Run {run+1}/{self.runs} ---")
                
                # Nettoyer les logs avant chaque run
                self.clean_logs()
                
                # Utiliser une seed différente pour chaque run
                seed = params['seed'] + run * 1000
                
                result = self.run_test(
                    params['machines'],
                    params['executors'],
                    params['delay'],
                    seed
                )
                
                if result:
                    run_results.append(result)
                    print(f"Result: avg_ratio={result['avg_ratio']:.4f}, "
                          f"total_tx={result['total_transactions']}, "
                          f"committed={result['total_committed']}")
            
            if run_results:
                # Calculer les statistiques agrégées
                ratios = [r['avg_ratio'] for r in run_results]
                scenario_results.append({
                    'params': params,
                    'mean_ratio': np.mean(ratios),
                    'std_ratio': np.std(ratios),
                    'min_ratio': np.min(ratios),
                    'max_ratio': np.max(ratios),
                    'runs': run_results
                })
        
        return scenario_results
    
    def plot_scenario(self, scenario_name, results, x_param, x_label):
        """
        Crée un graphique pour un scénario.
        """
        fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(14, 5))
        
        x_values = [r['params'][x_param] for r in results]
        means = [r['mean_ratio'] for r in results]
        stds = [r['std_ratio'] for r in results]
        
        # Graphique 1: Ratio moyen avec écart-type
        ax1.errorbar(x_values, means, yerr=stds, marker='o', capsize=5, linewidth=2, markersize=8)
        ax1.set_xlabel(x_label, fontsize=12)
        ax1.set_ylabel('Commit Ratio (c/t)', fontsize=12)
        ax1.set_title(f'{scenario_name}\nMean Commit Ratio', fontsize=14, fontweight='bold')
        ax1.grid(True, alpha=0.3)
        ax1.set_ylim([0, 1.1])
        
        # Graphique 2: Box plot de tous les runs
        all_runs = []
        for r in results:
            all_runs.append([run['avg_ratio'] for run in r['runs']])
        
        bp = ax2.boxplot(all_runs, labels=x_values, patch_artist=True)
        for patch in bp['boxes']:
            patch.set_facecolor('lightblue')
        ax2.set_xlabel(x_label, fontsize=12)
        ax2.set_ylabel('Commit Ratio (c/t)', fontsize=12)
        ax2.set_title(f'{scenario_name}\nDistribution', fontsize=14, fontweight='bold')
        ax2.grid(True, alpha=0.3, axis='y')
        ax2.set_ylim([0, 1.1])
        
        plt.tight_layout()
        return fig
    
    def generate_report(self, all_results):
        """
        Génère un rapport PDF avec tous les graphiques.
        """
        timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
        pdf_path = self.output_dir / f"benchmark_report_{timestamp}.pdf"
        
        with PdfPages(pdf_path) as pdf:
            # Page de titre
            fig = plt.figure(figsize=(8.5, 11))
            fig.text(0.5, 0.7, 'Distributed System Benchmark Report', 
                    ha='center', fontsize=20, fontweight='bold')
            fig.text(0.5, 0.6, f'Date: {datetime.now().strftime("%Y-%m-%d %H:%M:%S")}',
                    ha='center', fontsize=12)
            fig.text(0.5, 0.55, f'Number of runs per configuration: {self.runs}',
                    ha='center', fontsize=12)
            fig.text(0.5, 0.5, f'Duration per run: {self.duration} seconds',
                    ha='center', fontsize=12)
            plt.axis('off')
            pdf.savefig(fig, bbox_inches='tight')
            plt.close()
            
            # Générer les graphiques pour chaque scénario
            for scenario_name, results in all_results.items():
                if 'delay' in results[0]['params']:
                    fig = self.plot_scenario(scenario_name, results, 'delay', 'Delay (ms)')
                elif 'executors' in results[0]['params']:
                    fig = self.plot_scenario(scenario_name, results, 'executors', 'Number of Executors')
                elif 'machines' in results[0]['params']:
                    fig = self.plot_scenario(scenario_name, results, 'machines', 'Number of Machines')
                
                pdf.savefig(fig, bbox_inches='tight')
                plt.close()
            
            # Page de résumé des données
            fig, ax = plt.subplots(figsize=(8.5, 11))
            ax.axis('tight')
            ax.axis('off')
            
            summary_text = "Summary of Results\n" + "="*50 + "\n\n"
            
            for scenario_name, results in all_results.items():
                summary_text += f"\n{scenario_name}:\n"
                summary_text += "-" * 50 + "\n"
                for r in results:
                    param_str = ", ".join(f"{k}={v}" for k, v in r['params'].items())
                    summary_text += f"  {param_str}:\n"
                    summary_text += f"    Mean: {r['mean_ratio']:.4f} ± {r['std_ratio']:.4f}\n"
                    summary_text += f"    Range: [{r['min_ratio']:.4f}, {r['max_ratio']:.4f}]\n\n"
            
            ax.text(0.1, 0.9, summary_text, transform=ax.transAxes,
                   fontsize=10, verticalalignment='top', fontfamily='monospace')
            
            pdf.savefig(fig, bbox_inches='tight')
            plt.close()
        
        print(f"\n{'='*60}")
        print(f"Report generated: {pdf_path}")
        print(f"{'='*60}")
        
        # Sauvegarder aussi les résultats en JSON
        json_path = self.output_dir / f"benchmark_results_{timestamp}.json"
        with open(json_path, 'w') as f:
            json.dump(all_results, f, indent=2)
        print(f"Raw results saved: {json_path}")

def main():
    parser = argparse.ArgumentParser(description='Benchmark distributed system')
    parser.add_argument('--runs', type=int, default=10, help='Number of runs per configuration')
    parser.add_argument('--duration', type=int, default=30, help='Duration of each run in seconds')
    parser.add_argument('--output', type=str, default='benchmark_results', help='Output directory')
    
    args = parser.parse_args()
    
    runner = BenchmarkRunner(runs=args.runs, duration=args.duration, output_dir=args.output)
    
    # Définir les scénarios à tester
    all_results = {}
    
    # Scénario 1: Varier le délai entre transactions
    print("\n" + "="*60)
    print("SCENARIO 1: Impact of delay between transactions")
    print("="*60)
    scenario1_params = [
        {'machines': 2, 'executors': 2, 'delay': 100, 'seed': 10000},
        {'machines': 2, 'executors': 2, 'delay': 500, 'seed': 20000},
        {'machines': 2, 'executors': 2, 'delay': 1000, 'seed': 30000},
        {'machines': 2, 'executors': 2, 'delay': 2000, 'seed': 40000},
    ]
    all_results['Scenario 1: Varying Delay'] = runner.run_scenario(
        "Scenario 1: Varying Delay", scenario1_params
    )
    
    # Scénario 2: Varier le nombre d'executors
    print("\n" + "="*60)
    print("SCENARIO 2: Impact of number of executors")
    print("="*60)
    scenario2_params = [
        {'machines': 2, 'executors': 1, 'delay': 1000, 'seed': 50000},
        {'machines': 2, 'executors': 2, 'delay': 1000, 'seed': 60000},
        {'machines': 2, 'executors': 3, 'delay': 1000, 'seed': 70000},
        {'machines': 2, 'executors': 4, 'delay': 1000, 'seed': 80000},
    ]
    all_results['Scenario 2: Varying Executors'] = runner.run_scenario(
        "Scenario 2: Varying Executors", scenario2_params
    )
    
    # Scénario 3: Varier le nombre de machines
    print("\n" + "="*60)
    print("SCENARIO 3: Impact of number of machines")
    print("="*60)
    scenario3_params = [
        {'machines': 2, 'executors': 2, 'delay': 1000, 'seed': 90000},
        {'machines': 3, 'executors': 2, 'delay': 1000, 'seed': 100000},
        {'machines': 4, 'executors': 2, 'delay': 1000, 'seed': 110000},
    ]
    all_results['Scenario 3: Varying Machines'] = runner.run_scenario(
        "Scenario 3: Varying Machines", scenario3_params
    )
    
    # Générer le rapport
    runner.generate_report(all_results)
    
    print("\n" + "="*60)
    print("Benchmark completed successfully!")
    print("="*60)

if __name__ == "__main__":
    main()
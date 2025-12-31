# Distributed Resource Management System with 2PC Protocol

## Description du Projet

Ce projet implémente un système distribué de gestion de ressources utilisant le protocole Two-Phase Commit (2PC) pour assurer la cohérence des transactions distribuées.

### Architecture

- **Machine** : Participants qui hébergent des ressources locales
- **Executor** : Coordinateurs qui exécutent des réactions selon le protocole 2PC
- **ResourceManager** : Gère les ressources et leur verrouillage
- **Messages** : Protocole de communication sérialisé

## Compilation

```bash
javac *.java
```

## Utilisation

### 1. Lancement Manuel

#### Démarrer une Machine
```bash
java Machine --resource "(A,10)" --resource "(B,5)" --port 12345
```

#### Démarrer un Executor
```bash
java Executor --reaction "A+B->2C" --reaction "C->A" \
              --machine "127.0.0.1:12345" \
              --machine "127.0.0.1:12346" \
              --delay 1000 --seed 12345
```

### 2. Lancement avec Test.java

La classe `Test` lance automatiquement plusieurs machines et executors :

```bash
# Configuration par défaut (2 machines, 2 executors, 30 secondes)
java Test

# Configuration personnalisée
java Test --machines 3 --executors 4 --duration 60 --delay 500 --seed 12345
```

**Paramètres disponibles :**
- `--machines N` : Nombre de machines (défaut: 2)
- `--executors N` : Nombre d'executors (défaut: 2)
- `--duration N` : Durée en secondes (défaut: 30)
- `--delay N` : Délai entre réactions en ms (défaut: 1000)
- `--seed N` : Seed pour la génération aléatoire (défaut: timestamp)

### 3. Analyse Statistique avec benchmark.py

Le script Python effectue plusieurs exécutions et génère des graphiques :

#### Installation des dépendances
```bash
pip3 install numpy matplotlib
```

#### Lancement du benchmark
```bash
# Configuration par défaut (10 runs de 30 secondes chacun)
python3 benchmark.py

# Configuration personnalisée
python3 benchmark.py --runs 15 --duration 45 --output results
```

**Paramètres disponibles :**
- `--runs N` : Nombre d'exécutions par configuration (défaut: 10)
- `--duration N` : Durée de chaque exécution en secondes (défaut: 30)
- `--output DIR` : Répertoire de sortie (défaut: benchmark_results)

#### Scénarios testés

Le script teste automatiquement 3 scénarios :

1. **Impact du délai entre transactions** : Teste avec delays de 100ms, 500ms, 1000ms, 2000ms
2. **Impact du nombre d'executors** : Teste avec 1, 2, 3, 4 executors
3. **Impact du nombre de machines** : Teste avec 2, 3, 4 machines

#### Résultats générés

- **PDF avec graphiques** : `benchmark_results/benchmark_report_YYYYMMDD_HHMMSS.pdf`
  - Graphiques de ratio moyen avec écart-type
  - Box plots de distribution
  - Résumé textuel des résultats

- **JSON avec données brutes** : `benchmark_results/benchmark_results_YYYYMMDD_HHMMSS.json`

## Interprétation des Résultats

Le **commit ratio (c/t)** est le rapport entre :
- **c** : nombre de transactions committées
- **t** : nombre total de transactions lancées

**Analyse attendue :**

1. **Délai faible** (100-500ms) → Ratio plus bas
   - Plus de contention sur les ressources
   - Plus de transactions avortées

2. **Délai élevé** (1000-2000ms) → Ratio plus élevé
   - Moins de contention
   - Ressources disponibles plus souvent

3. **Plus d'executors** → Ratio diminue
   - Plus de compétition pour les mêmes ressources
   - Plus de conflits

4. **Plus de machines** → Ratio peut augmenter
   - Distribution des ressources
   - Moins de contention locale

## Structure des Logs

### Logs Machine
```
Machine initialized at 10.67.10.5:12345
PREPARE phase for transaction abc123
Sent vote YES for transaction abc123
Transaction abc123 COMMITTED
Current inventory: {A=9, B=10}
```

### Logs Executor
```
=== Starting transaction abc123 for reaction: A + B -> 2C ===
Searching A on 10.67.10.5:12345...
FOUND A on 10.67.10.5:12345
Transaction abc123 COMMITTED
Statistics: Total=10, Committed=9, Aborted=1, Ratio=0.9
```

## Tests sur Machines Distantes

Pour tester sur plusieurs machines de l'université :

1. **Sur Machine 1** (ex: 192.168.1.10)
```bash
java Machine --resource "(A,10)" --port 12345
```

2. **Sur Machine 2** (ex: 192.168.1.11)
```bash
java Machine --resource "(B,10)" --port 12345
```

3. **Sur Machine 3** (ex: 192.168.1.12)
```bash
java Executor --reaction "A+B->2C" \
              --machine "192.168.1.10:12345" \
              --machine "192.168.1.11:12345" \
              --delay 1000 --seed 12345
```

**Important :** Collectez les logs de chaque machine et incluez-les dans votre soumission.

## Choix de Design

### Protocole 2PC
- **Phase 1 (PREPARE)** : Découverte et verrouillage des ressources
- **Phase 2 (DECISION)** : Commit ou Abort atomique

### Synchronisation
- `ResourceManager` utilise des verrous pour éviter les race conditions
- Verrouillage au niveau ressource (fine-grained locking)
- `ConcurrentHashMap` pour l'inventaire

### ThreadPool dans Machine
- Pool de threads fixe (10 par défaut)
- Réutilisation des threads pour efficacité
- Gestion automatique de la queue

### Seeds Aléatoires
- Reproductibilité des tests
- Seeds différentes pour chaque executor
- Permet la validation des résultats

## Problèmes Connus et Solutions

### "Address already in use"
**Cause :** Port déjà utilisé
**Solution :** 
```bash
# Trouver le processus
lsof -i :12345
# Tuer le processus
kill -9 <PID>
```

### Transactions toujours avortées
**Cause :** Ressources insuffisantes
**Solution :** Augmenter les quantités initiales dans Test.java

### Logs non générés
**Cause :** Permissions ou répertoire protégé
**Solution :** Lancer depuis un répertoire avec droits d'écriture

## Auteurs

[Votre groupe - Noms des membres]

## Date de Soumission

Deadline : 11 décembre 2025, 12h00
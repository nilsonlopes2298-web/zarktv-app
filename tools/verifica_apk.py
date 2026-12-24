#!/usr/bin/env python3
"""Confere se a otimização (R8) não quebrou as telas do app.

Em dez/2026 o R8 gerou, na tela principal do ZarkTV TV, código que zerava o "Composer" e o usava logo
depois: o app fechava sempre ao abrir. A compilação passava sem erro nenhum. Este script segue os valores
em cada função e acusa qualquer uso de um Composer que com certeza está vazio.

Uso: verifica_apk.py arquivo.apk [...]   (sai com erro 1 se achar defeito). Precisa de: pip install androguard
"""
import re
import sys

from loguru import logger

logger.remove()
from androguard.core.apk import APK
from androguard.core.dex import DEX

RECEPTOR = re.compile(r"^(v\d+)\b")


def defeitos(metodo):
    vazio, achados, pos = set(), [], 0
    for ins in metodo.get_instructions():
        nome, saida = ins.get_name(), ins.get_output()
        alvo = RECEPTOR.match(saida)
        reg = int(alvo.group(1)[1:]) if alvo else None
        if nome.startswith(("invoke-virtual", "invoke-interface")):
            if reg in vazio and re.search(r"Landroidx/compose/runtime/Composer(Impl)?;->", saida):
                achados.append((pos, nome, saida))
        elif nome.startswith(("goto", "return", "throw")):
            vazio.clear()
        elif nome.startswith(("if-", "packed", "sparse", "monitor", "iput", "sput", "aput", "check-cast", "fill", "nop", "invoke")):
            pass
        elif reg is not None:
            origem = re.search(r", v(\d+)\s*$", saida) if nome.startswith("move-object") else None
            nulo = bool(re.fullmatch(r"v\d+, 0", saida.strip())) if nome in ("const/4", "const/16", "const") else (
                origem is not None and int(origem.group(1)) in vazio)
            vazio.discard(reg)
            if "wide" in nome or nome.endswith(("long", "double")):
                vazio.discard(reg + 1)
            if nulo:
                vazio.add(reg)
        pos += ins.get_length() // 2
    return achados


ruim = False
for caminho in sys.argv[1:]:
    apk, total, funcoes = APK(caminho), 0, 0
    for bruto in apk.get_all_dex():
        for classe in DEX(bruto).get_classes():
            if "/channelbox/" not in classe.get_name():
                continue
            for metodo in classe.get_methods():
                if not metodo.get_code():
                    continue
                funcoes += 1
                achados = defeitos(metodo)
                total += len(achados)
                for pos, nome, saida in achados[:2]:
                    print(f"DEFEITO {classe.get_name()}{metodo.get_name()} @{pos}: {nome} {saida[:150]}")
    if funcoes == 0:
        print("nenhuma função do app encontrada: a verificação não vale")
        total += 1
    print(f"{'REPROVADO' if total else 'OK'} {caminho} ({apk.get_package()} {apk.get_androidversion_name()}): {funcoes} funções, {total} defeito(s)")
    ruim |= total > 0
sys.exit(1 if ruim else 0)

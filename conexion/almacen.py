"""Índice SQLite con búsqueda de texto completo (FTS5) sobre los apuntes."""

from __future__ import annotations

import sqlite3
import threading
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterable

ESQUEMA = """
CREATE TABLE IF NOT EXISTS notas (
    id            INTEGER PRIMARY KEY,
    ruta          TEXT NOT NULL UNIQUE,
    titulo        TEXT NOT NULL,
    materia       TEXT NOT NULL,
    fecha         TEXT NOT NULL,
    tipo          TEXT NOT NULL,
    bytes         INTEGER NOT NULL,
    huella        TEXT NOT NULL,
    etiquetas     TEXT NOT NULL DEFAULT '',
    texto         TEXT NOT NULL DEFAULT '',
    ocr_estado    TEXT NOT NULL DEFAULT 'pendiente',
    creado        TEXT NOT NULL,
    actualizado   TEXT NOT NULL,
    doc_id        TEXT NOT NULL DEFAULT '',
    rol           TEXT NOT NULL DEFAULT '',
    ruta_xopp     TEXT NOT NULL DEFAULT '',
    modificado_en TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_notas_huella  ON notas(huella);
CREATE INDEX IF NOT EXISTS idx_notas_materia ON notas(materia, fecha DESC);
CREATE INDEX IF NOT EXISTS idx_notas_doc_id  ON notas(doc_id);

CREATE VIRTUAL TABLE IF NOT EXISTS busqueda USING fts5(
    titulo, materia, etiquetas, texto,
    content='notas', content_rowid='id',
    tokenize="unicode61 remove_diacritics 2"
);

CREATE TRIGGER IF NOT EXISTS notas_ai AFTER INSERT ON notas BEGIN
    INSERT INTO busqueda(rowid, titulo, materia, etiquetas, texto)
    VALUES (new.id, new.titulo, new.materia, new.etiquetas, new.texto);
END;
CREATE TRIGGER IF NOT EXISTS notas_ad AFTER DELETE ON notas BEGIN
    INSERT INTO busqueda(busqueda, rowid, titulo, materia, etiquetas, texto)
    VALUES ('delete', old.id, old.titulo, old.materia, old.etiquetas, old.texto);
END;
CREATE TRIGGER IF NOT EXISTS notas_au AFTER UPDATE ON notas BEGIN
    INSERT INTO busqueda(busqueda, rowid, titulo, materia, etiquetas, texto)
    VALUES ('delete', old.id, old.titulo, old.materia, old.etiquetas, old.texto);
    INSERT INTO busqueda(rowid, titulo, materia, etiquetas, texto)
    VALUES (new.id, new.titulo, new.materia, new.etiquetas, new.texto);
END;
"""


def ahora() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


class Almacen:
    """La ventana, el vigilante y el servidor de subida comparten una sola
    conexión; sqlite3 no admite uso simultáneo, así que todo pasa por un
    candado reentrante."""

    def __init__(self, ruta_bd: Path):
        self._candado = threading.RLock()
        self.cx = sqlite3.connect(ruta_bd, check_same_thread=False)
        self.cx.row_factory = sqlite3.Row
        self.cx.execute("PRAGMA journal_mode=WAL")
        self._migrar_si_existe()
        self.cx.executescript(ESQUEMA)
        self.cx.commit()

    def _migrar_si_existe(self) -> None:
        """Migración segura para bases `indice.sqlite3` anteriores sin perder notas."""
        tablas = {
            r["name"]
            for r in self.cx.execute(
                "SELECT name FROM sqlite_master WHERE type='table'"
            ).fetchall()
        }
        if "notas" not in tablas:
            return
        columnas = {
            r["name"]
            for r in self.cx.execute("PRAGMA table_info(notas)").fetchall()
        }
        nuevas = (
            ("doc_id", "TEXT NOT NULL DEFAULT ''"),
            ("rol", "TEXT NOT NULL DEFAULT ''"),
            ("ruta_xopp", "TEXT NOT NULL DEFAULT ''"),
            ("modificado_en", "TEXT NOT NULL DEFAULT ''"),
        )
        for nombre, definicion in nuevas:
            if nombre not in columnas:
                self.cx.execute(f"ALTER TABLE notas ADD COLUMN {nombre} {definicion}")
        self.cx.execute("CREATE INDEX IF NOT EXISTS idx_notas_doc_id ON notas(doc_id)")
        self.cx.commit()

    def cerrar(self) -> None:
        with self._candado:
            self.cx.close()

    # --- escritura -------------------------------------------------------
    def existe_huella(self, huella: str) -> sqlite3.Row | None:
        with self._candado:
            return self.cx.execute(
                "SELECT * FROM notas WHERE huella = ? LIMIT 1", (huella,)
            ).fetchone()

    def por_doc_id(self, doc_id: str) -> sqlite3.Row | None:
        if not doc_id:
            return None
        with self._candado:
            return self.cx.execute(
                "SELECT * FROM notas WHERE doc_id = ? LIMIT 1", (doc_id,)
            ).fetchone()

    def por_ruta(self, ruta: str) -> sqlite3.Row | None:
        if not ruta:
            return None
        with self._candado:
            return self.cx.execute(
                "SELECT * FROM notas WHERE ruta = ? OR ruta_xopp = ? LIMIT 1",
                (ruta, ruta),
            ).fetchone()

    def notas_sincronizables(self) -> list[sqlite3.Row]:
        with self._candado:
            return self.cx.execute(
                "SELECT * FROM notas WHERE doc_id != '' OR ruta_xopp != '' OR tipo = 'xopp' "
                "ORDER BY actualizado DESC"
            ).fetchall()

    def registrar(self, nota: dict[str, Any]) -> int:
        with self._candado:
            campos = {**nota, "creado": ahora(), "actualizado": ahora()}
            columnas = ", ".join(campos)
            marcas = ", ".join(f":{c}" for c in campos)
            cur = self.cx.execute(
                f"INSERT OR REPLACE INTO notas ({columnas}) VALUES ({marcas})", campos
            )
            self.cx.commit()
            return int(cur.lastrowid)

    def actualizar(self, id_nota: int, **campos: Any) -> None:
        if not campos:
            return
        with self._candado:
            campos["actualizado"] = ahora()
            asignaciones = ", ".join(f"{c} = :{c}" for c in campos)
            self.cx.execute(
                f"UPDATE notas SET {asignaciones} WHERE id = :id",
                {**campos, "id": id_nota},
            )
            self.cx.commit()

    def olvidar(self, ids: Iterable[int]) -> int:
        ids = list(ids)
        if not ids:
            return 0
        with self._candado:
            marcas = ",".join("?" * len(ids))
            cur = self.cx.execute(f"DELETE FROM notas WHERE id IN ({marcas})", ids)
            self.cx.commit()
            return cur.rowcount

    # --- lectura ---------------------------------------------------------
    def obtener(self, id_nota: int) -> sqlite3.Row | None:
        with self._candado:
            return self.cx.execute(
                "SELECT * FROM notas WHERE id = ?", (id_nota,)
            ).fetchone()

    def todas(self) -> list[sqlite3.Row]:
        with self._candado:
            return self.cx.execute("SELECT * FROM notas ORDER BY fecha DESC").fetchall()

    def materias(self) -> list[tuple[str, int]]:
        with self._candado:
            filas = self.cx.execute(
                "SELECT materia, COUNT(*) n FROM notas GROUP BY materia ORDER BY n DESC"
            ).fetchall()
        return [(f["materia"], f["n"]) for f in filas]

    def pendientes_ocr(self, limite: int = 50) -> list[sqlite3.Row]:
        with self._candado:
            return self.cx.execute(
                "SELECT * FROM notas WHERE ocr_estado = 'pendiente' "
                "ORDER BY fecha DESC LIMIT ?",
                (limite,),
            ).fetchall()

    def buscar(
        self, consulta: str = "", materia: str = "", limite: int = 100
    ) -> list[sqlite3.Row]:
        condiciones, params = [], []
        if materia:
            condiciones.append("n.materia = ?")
            params.append(materia)

        if consulta.strip():
            expresion = _expresion_fts(consulta)
            sql = (
                "SELECT n.*, snippet(busqueda, 3, '<b>', '</b>', '…', 14) AS extracto "
                "FROM busqueda b JOIN notas n ON n.id = b.rowid "
                "WHERE busqueda MATCH ?"
            )
            params.insert(0, expresion)
            if condiciones:
                sql += " AND " + " AND ".join(condiciones)
            sql += " ORDER BY bm25(busqueda, 8.0, 4.0, 6.0, 1.0), n.fecha DESC LIMIT ?"
        else:
            sql = "SELECT n.*, '' AS extracto FROM notas n"
            if condiciones:
                sql += " WHERE " + " AND ".join(condiciones)
            sql += " ORDER BY n.fecha DESC, n.id DESC LIMIT ?"

        params.append(limite)
        with self._candado:
            try:
                return self.cx.execute(sql, params).fetchall()
            except sqlite3.OperationalError:
                return []


def _expresion_fts(consulta: str) -> str:
    """Convierte texto libre en una consulta FTS5 segura y tolerante (prefijos)."""
    piezas = []
    for palabra in consulta.split():
        limpia = "".join(c for c in palabra if c.isalnum() or c in "-_áéíóúüñÁÉÍÓÚÜÑ")
        if limpia:
            piezas.append(f'"{limpia}"*')
    return " ".join(piezas) or '""'

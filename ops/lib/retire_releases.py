#!/usr/bin/env python3
"""Retire superseded portfolio images after traffic and rollback are verified."""

from __future__ import annotations

import re
import subprocess
import sys
from collections import Counter
from dataclasses import dataclass


RELEASE_TAG = re.compile(r"[0-9a-f]{40}")


@dataclass(frozen=True)
class Container:
    id: str
    name: str
    status: str
    image_id: str
    image_ref: str


def docker(*args: str) -> str:
    return subprocess.check_output(["docker", *args], text=True).strip()


def containers() -> list[Container]:
    ids = docker("container", "ls", "-aq", "--no-trunc").splitlines()
    rows = docker(
        "container", "inspect", "-f",
        "{{.Id}} {{.Name}} {{.State.Status}} {{.Image}} {{.Config.Image}}", *ids,
    )
    return [Container(*row.split()) for row in rows.splitlines()]


def report(message: str) -> None:
    print(f"deploy: {message}", file=sys.stderr)


def retire(active_backend: str, active_frontend: str, previous_backend: str, previous_frontend: str) -> bool:
    inventory = containers()
    by_name = {item.name.removeprefix("/"): item for item in inventory}
    active = (by_name[active_backend], by_name[active_frontend])
    previous = (by_name[previous_backend], by_name[previous_frontend])
    if all(current.image_ref == prior.image_ref for current, prior in zip(active, previous)):
        return True

    protected = {item.image_id for item in (*active, *previous)}
    obsolete = {}
    for item in active:
        repository, _, tag = item.image_ref.rpartition(":")
        if not RELEASE_TAG.fullmatch(tag):
            continue
        entries = docker("image", "ls", "--no-trunc", "--format", "{{.Repository}}:{{.Tag}} {{.ID}}", repository)
        for row in entries.splitlines():
            ref, image_id = row.split()
            if RELEASE_TAG.fullmatch(ref.rsplit(":", 1)[-1]) and image_id not in protected:
                obsolete[ref] = image_id

    references = Counter(item.image_id for item in inventory)
    obsolete_ids = set(obsolete.values())
    archive = re.compile(
        rf"(?:{re.escape(active_frontend)}-previous(?:-\d{{14}})?|"
        rf"{re.escape(active_frontend)}-failed-\d{{14}}|"
        r"portfolio-backend-(?:blue|green)-(?:retired|failed)-\d{14})"
    )
    complete = True
    for item in inventory:
        name = item.name.removeprefix("/")
        if item.image_id not in obsolete_ids or item.status != "exited" or not archive.fullmatch(name):
            continue
        try:
            docker("container", "rm", item.id)
        except subprocess.CalledProcessError:
            complete = False
            continue
        references[item.image_id] -= 1
        report(f"중지된 이전 배포 컨테이너 정리: {name}")

    for ref, image_id in obsolete.items():
        if references[image_id]:
            report(f"컨테이너가 참조하는 이전 이미지 보존: {ref}")
            continue
        try:
            docker("image", "rm", "--no-prune", ref)
        except subprocess.CalledProcessError:
            complete = False
            continue
        report(f"이전 배포 이미지 정리: {ref}")
    return complete


if __name__ == "__main__":
    try:
        success = retire(*sys.argv[1:])
    except (OSError, subprocess.CalledProcessError, KeyError, ValueError) as error:
        report(f"이전 배포 이미지 목록을 확인하지 못했습니다: {error}")
        sys.exit(1)
    sys.exit(0 if success else 1)

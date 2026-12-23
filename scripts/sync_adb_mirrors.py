#!/usr/bin/env python3
"""三上游镜像周更脚本（光实验室.md 需求⑦）
从上游拉取最新提交, 推成 adb.quan.xian.zhi.xie 的 mirror/* 分支;
上游删库也不影响: 拉取失败时保留现有镜像并记录。
供每周定时任务调用: python3 /home/z/my-project/scripts/workspace/adb_quanxian/scripts/sync_adb_mirrors.py
"""
import subprocess
import sys
import os

WS = "/home/z/my-project/scripts/workspace/adb_quanxian"
MIRRORS = [
    # (本地目录, 上游 url, 镜像分支)
    ("upstream/guang-lab",
     "https://github.com/Yukstarlight/guang-lab.git",
     "mirror/guang-lab"),
    ("upstream/AccessibilityManager",
     "https://github.com/luqijun9/AccessibilityManager.git",
     "mirror/accessibility-manager"),
    ("upstream/ShizukuRunner",
     "https://github.com/WuDi-ZhanShen/ShizukuRunner.git",
     "mirror/shizukurunner"),
]


def adb_remote():
    """目标远端(带 token)取自本仓 origin。"""
    return subprocess.check_output(
        ["git", "-C", WS, "remote", "get-url", "origin"]).decode().strip()


def run(cmd, cwd):
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=600)
    return r.returncode, (r.stdout + r.stderr).strip()


def main():
    remote = adb_remote()
    report = []
    for d, upstream, branch in MIRRORS:
        path = os.path.join(WS, d)
        if not os.path.isdir(os.path.join(path, ".git")):
            # 本地不存在(环境被清理) -> 重新克隆
            rc, out = run(["git", "clone", upstream, path], WS)
            if rc != 0:
                report.append(f"[{branch}] 克隆失败: {out[-200:]}")
                continue
        rc, out = run(["git", "fetch", "origin", "--tags"], path)
        if rc != 0:
            # 上游删库/改名: 镜像保留, 记录
            report.append(f"[{branch}] 上游拉取失败(可能已删库, 镜像保留现状): {out[-160:]}")
            continue
        before = run(["git", "rev-parse", "HEAD"], path)[1][:8]
        run(["git", "reset", "--hard", "origin/HEAD"], path)
        run(["git", "clean", "-fdx"], path) if False else None
        after = run(["git", "rev-parse", "HEAD"], path)[1][:8]
        prc, pout = run(["git", "push", "--force", remote,
                         f"HEAD:refs/heads/{branch}"], path)
        if prc != 0:
            report.append(f"[{branch}] 推送失败: {pout[-200:]}")
        else:
            moved = "有更新" if before != after else "无更新"
            report.append(f"[{branch}] {moved}: {after}")
    print("\n".join(report))
    if all("推送失败" not in r and "克隆失败" not in r for r in report):
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())

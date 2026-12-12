# -*- coding: utf-8 -*-
"""SanrOpt 一键构建：javac 直编 -> 打 jar -> 产物校验。

为什么不用 Loom/Gradle：MC 26.2 起 Mojang 发布未混淆 jar，Fabric 不再维护 Yarn，
官方类名即运行时类名，不需要 refmap / remap。本机已有完整的
26.2 客户端 jar + libraries + fabric-api，直接 javac 编译最可控、可离线。

用法：
    python build_local.py            # 编译 + 打包 + 校验
    python build_local.py --no-jar   # 只编译
"""
import json
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MC_BASE = Path("F:/桌面/桌面/.minecraft/versions/26.2-Fabric 0.19.5")
MC_JAR = MC_BASE / "26.2-Fabric 0.19.5.jar"
LIBS = Path("F:/桌面/桌面/.minecraft/libraries")
FAPI = MC_BASE / "mods" / "fabric-api-0.159.0+26.2.jar"

DEPS = ROOT / ".deps"
SRC = ROOT / "src" / "main" / "java"
MODS = MC_BASE / "mods"
RES = ROOT / "src" / "main" / "resources"
CLASSES = ROOT / "build" / "classes"
JAR_OUT = ROOT / "build" / "libs" / "sanropt-1.0.0+26.2.jar"
ARGFILE = ROOT / "build" / "javac.args"

JAVA_FILES = sorted(SRC.rglob("*.java"))
MIXIN_CLASSES = ["FrameSampleMixin", "ParticleProbeMixin", "StringSplitterCacheMixin",
                 "GlyphMatrixScratchMixin", "ScreenRectangleScratchMixin",
                 "GuiBoundsScratchMixin", "GlyphTextureSetupMixin", "ItemFrameOffsetMixin",
                 "QuadListCopyMixin", "ClientChunkStoragePresizeMixin", "BidiFastPathMixin",
                 "MoreCullingFilterMixin", "MorpherCanonicalKeyMixin", "MorpherModelIdDedupMixin", "MorpherAwaitNonBlockingMixin", "MorpherMotionSourceGuardMixin",
                 "MeteorSystemsCacheMixin", "MeteorModulesCacheMixin", "MeteorModulesInstanceMixin", "LotusToastCacheMixin",
                 "ChlorideSortMixin", "SodiumFaceCullMixin", "HalfmasaCellCacheMixin",
                 "XaeroDimensionListMixin",                  "MalilibTimeFormatterMixin", "GuiBoundsColoredMixin",
                 "CarbonIrisStubFixMixin",
                 "FixMovingPistonFlickerMixin", "RenderPipelineBuilderAccessor",
                 "FixTextBackgroundDepthMixin", "FixVehicleTeleportJitterMixin",
                 "FixRespawnToggleKeysMixin", "FastCraftingResultMixin", "FastFurnaceRecipeMixin", "FastRecipeIndexMixin", "FastDebugRendererSkipMixin", "FastFovShortCircuitMixin", "StartupTitleMixin", "StartupFrameMixin", "ModMenuUpdateCheckMixin", "MeteorTitleCreditsUpdateMixin", "PresenceFootstepsUpdateCheckMixin", "FastIpPingMixin"]

# 硬性承诺：源码里不允许出现任何「修改视频设置」的调用。
FORBIDDEN_PATTERNS = [
    r"renderDistance\(\)\.set\(",
    r"simulationDistance\(\)\.set\(",
    r"particles\(\)\.set\(",
    r"entityShadows\(\)\.set\(",
    r"cloudStatus\(\)\.set\(",
    r"mipmapLevels\(\)\.set\(",
    r"guiScale\(\)\.set\(",
    r"setReturnValue\s*\(\s*null\s*\)",   # 探针不得 cancel 粒子
]


def prepare_deps():
    DEPS.mkdir(parents=True, exist_ok=True)
    if not any(DEPS.glob("fabric-*.jar")):
        print("[1/5] 解出 fabric-api 子模块 ...")
        with zipfile.ZipFile(FAPI) as z:
            for name in z.namelist():
                if name.startswith("META-INF/jars/") and name.endswith(".jar"):
                    (DEPS / Path(name).name).write_bytes(z.read(name))
    else:
        print("[1/5] fabric-api 子模块已就绪")


def build_classpath():
    jars = [MC_JAR]
    jars += sorted(DEPS.glob("*.jar"))
    jars += sorted(p for p in LIBS.rglob("*.jar") if p.is_file())

    # MoreCulling 补丁需要编译期看到它的类。
    # 这两项缺失时编译会报明确错误，而不是在运行时静默失效。
    moreculling = sorted(MODS.glob("moreculling-fabric-26.2-*.jar"))
    if not moreculling:
        raise SystemExit("缺少 moreculling-fabric-26.2-*.jar，无法编译 MoreCullingFilterMixin")
    jars.append(moreculling[-1])

    mixinextras = sorted((MC_BASE / ".fabric" / "processedMods").glob("mixinextras-*.jar"))
    if not mixinextras:
        raise SystemExit("缺少 .fabric/processedMods/mixinextras-*.jar，无法编译 Operation 引用")
    jars.append(mixinextras[-1])

    # 第三方热路径补丁的编译期依赖（运行时都是软依赖，require=0）
    # 每个条目可以有多个候选模式：优先按文件名匹配，找不到再按 mod id 在 mods 里扫描。
    third_party_globs = [
        (("sparkle-morpher-*.jar",), "sparkle_morpher"),
        (("meteor-client-26.2-*.jar",), "meteor-client"),
        (("meteor-sanr-*.jar", "Meteor Sanr*.jar"), "sanr"),
        (("chloride-FABRIC-mc26.2-*.jar",), "chloride"),
        (("*sodium-fabric-*.jar",), "sodium"),
        (("*xaeroworldmap-fabric-*.jar",), "xaeroworldmap"),
        (("malilib-fabric-26.2-*.jar",), "malilib"),
    ]

    def _jar_mod_id(path):
        try:
            with zipfile.ZipFile(path) as z:
                data = json.loads(z.read("fabric.mod.json").decode("utf-8-sig"))
                return data.get("id")
        except Exception:
            return None

    for patterns, mod_id in third_party_globs:
        matches = []
        for pattern in patterns:
            matches += sorted(MODS.glob(pattern))
        matches = sorted(set(matches))
        if not matches and mod_id:
            # 文件名被改过（例如重命名成中文）时，退回到按 mod id 扫描。
            for p in sorted(MODS.glob("*.jar")):
                if _jar_mod_id(p) == mod_id:
                    matches = [p]
                    break
        if not matches:
            raise SystemExit("缺少 %s 或 mod id=%s 的 jar，无法编译第三方热路径补丁"
                             % (" / ".join(patterns), mod_id))
        jars.append(matches[-1])

    # Mod Menu 是可选依赖：装了就能在「模组」菜单里打开配置界面。
    # 没装时跳过入口类，保证 mod 本体照常加载。
    modmenu = sorted(MODS.glob("*modmenu-*.jar"))
    if modmenu:
        jars.append(modmenu[-1])
    else:
        for f in [p for p in JAVA_FILES if p.name == "SanrOptModMenu.java"]:
            JAVA_FILES.remove(f)
        print("      注意: 未找到 Mod Menu，跳过 SanrOptModMenu（模组菜单入口不可用）")

    missing = [str(p) for p in jars[:2] if not p.is_file()]
    if missing:
        raise SystemExit("缺少依赖 jar: " + ", ".join(missing))
    return jars


def compile_sources(jars):
    print("[2/5] javac 编译 %d 个源文件 ..." % len(JAVA_FILES))
    CLASSES.mkdir(parents=True, exist_ok=True)
    for old in CLASSES.rglob("*.class"):
        old.unlink()

    cp = ";".join(str(p).replace("\\", "/") for p in jars)
    lines = [
        "--release", "25",
        "-proc:none",
        "-encoding", "UTF-8",
        "-Xlint:none",
        "-cp", '"%s"' % cp,
        "-d", '"%s"' % str(CLASSES).replace("\\", "/"),
    ]
    for f in JAVA_FILES:
        lines.append('"%s"' % str(f).replace("\\", "/"))
    ARGFILE.parent.mkdir(parents=True, exist_ok=True)
    ARGFILE.write_text("\n".join(lines), encoding="utf-8")

    javac = shutil.which("javac")
    if not javac:
        raise SystemExit("找不到 javac（需要 JDK 25）")
    r = subprocess.run([javac, "@" + str(ARGFILE)], capture_output=True)
    out = (r.stdout + r.stderr).decode("utf-8", errors="replace")
    print(out.strip()[:8000] if out.strip() else "(javac 无输出)")
    if r.returncode != 0:
        raise SystemExit("javac 退出码: %d —— 编译失败，停止打包" % r.returncode)
    print("      javac 退出码: 0")


def check_source_guarantees():
    print("[3/5] 校验「不改画质」硬性承诺 ...")
    problems = []
    for f in JAVA_FILES:
        text = f.read_text(encoding="utf-8")
        stripped = "\n".join(
            line for line in text.splitlines()
            if not line.strip().startswith(("*", "//", "/*"))
        )
        for pat in FORBIDDEN_PATTERNS:
            # 「不得返回 null」只针对粒子探针（防止 cancel 粒子渲染）。
            # 其它 mixin 用 setReturnValue(null) 表示「本帧未就绪」，不改变画面内容。
            if pat == r"setReturnValue\s*\(\s*null\s*\)" and "Particle" not in f.name:
                continue
            if re.search(pat, stripped):
                problems.append("%s 命中禁用模式 %s" % (f.name, pat))
    if problems:
        for p in problems:
            print("      ✗ " + p)
        raise SystemExit("源码违反「不改画质」约束，停止打包")
    print("      ✓ 无视频设置写入、无粒子 cancel")


def package_jar():
    print("[4/5] 打包 %s ..." % JAR_OUT.name)
    JAR_OUT.parent.mkdir(parents=True, exist_ok=True)
    if JAR_OUT.exists():
        JAR_OUT.unlink()
    with zipfile.ZipFile(JAR_OUT, "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(CLASSES.rglob("*.class")):
            z.write(f, str(f.relative_to(CLASSES)).replace("\\", "/"))
        for f in sorted(RES.rglob("*")):
            if f.is_file():
                z.write(f, str(f.relative_to(RES)).replace("\\", "/"))
    print("      jar 大小: %.1f KB" % (JAR_OUT.stat().st_size / 1024.0))


def verify():
    print("[5/5] 产物校验 ...")
    ok = True
    with zipfile.ZipFile(JAR_OUT) as z:
        names = set(z.namelist())

        meta = json.loads(z.read("fabric.mod.json"))
        if meta.get("id") != "sanropt" or "Ansanr" not in meta.get("authors", []):
            print("      ✗ fabric.mod.json 的 id / authors 不对")
            ok = False
        else:
            print("      ✓ fabric.mod.json id=sanropt authors=Ansanr")

        mix = json.loads(z.read("sanropt.mixins.json"))
        listed = mix.get("client", [])
        if sorted(listed) != sorted(MIXIN_CLASSES):
            print("      ✗ mixins.json 的 client 清单不符: %s" % listed)
            ok = False
        else:
            print("      ✓ mixins.json 列出 %d 个 client mixin" % len(listed))

        expected = []
        for f in JAVA_FILES:
            rel = f.relative_to(SRC).with_suffix(".class")
            expected.append(str(rel).replace("\\", "/"))
        missing = [e for e in expected if e not in names]
        if missing:
            print("      ✗ 缺 class: %s" % missing)
            ok = False
        else:
            print("      ✓ 源文件对应的 %d 个 class 全部在 jar 中（jar 内 class 共 %d 个）"
                  % (len(expected), sum(1 for n in names if n.endswith(".class"))))

        # 坑 14：mixin 类里不能有 public static 字段（启动期崩溃）
        javap = shutil.which("javap")
        bad_static = []
        if javap:
            for cls in MIXIN_CLASSES:
                full = "com.ansanr.sanropt.mixin." + cls
                r = subprocess.run(
                    [javap, "-p", "-classpath", str(CLASSES), full],
                    capture_output=True)
                text = (r.stdout + r.stderr).decode("utf-8", errors="replace")
                for line in text.splitlines():
                    if "public static" in line and "(" not in line:
                        bad_static.append(cls + ": " + line.strip())
        if bad_static:
            print("      ✗ mixin 含 public static 字段（会启动崩溃）:")
            for line in bad_static:
                print("        " + line)
            ok = False
        else:
            print("      ✓ mixin 无 public static 字段")

        # 全部 inject 都 require=0：映射变了也只是静默失效
        for cls in MIXIN_CLASSES:
            src = (SRC / "com/ansanr/sanropt/mixin" / (cls + ".java")).read_text(
                encoding="utf-8")
            # 按出现次数比对，避免 @At("HEAD") 的内层括号干扰正则
            injects = src.count("@Inject(")
            requires = src.count("require = 0")
            if requires < injects:
                print("      ✗ %s 有 %d 个注入但只有 %d 处 require=0"
                      % (cls, injects, requires))
                ok = False
        if ok:
            print("      ✓ 所有 @Inject 均 require=0")

    print()
    print("=" * 56)
    print("✅ 全部通过" if ok else "❌ 有校验项失败，请勿部署")
    print("产物: %s" % JAR_OUT)
    print("=" * 56)
    return 0 if ok else 1


def main():
    prepare_deps()
    jars = build_classpath()
    print("      classpath jar 数: %d" % len(jars))
    check_source_guarantees()
    compile_sources(jars)
    if "--no-jar" in sys.argv:
        print("--no-jar：跳过打包与校验")
        return 0
    package_jar()
    return verify()


if __name__ == "__main__":
    sys.exit(main())

import { useEffect, useRef } from "react";
import * as THREE from "three";
import type { Theme } from "./Landing";

type SceneRefs = {
  applyTheme: (theme: Theme) => void;
};

export function HeroScene({ theme }: { theme: Theme }) {
  const containerRef = useRef<HTMLDivElement>(null);
  const refs = useRef<SceneRefs | null>(null);
  const themeRef = useRef<Theme>(theme);
  themeRef.current = theme;

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    if (typeof WebGLRenderingContext === "undefined") return;

    let renderer: THREE.WebGLRenderer | undefined;
    let rafId = 0;

    try {
      renderer = new THREE.WebGLRenderer({
        antialias: true,
        alpha: false,
        powerPreference: "high-performance",
      });
    } catch {
      return;
    }

    const prefersReduced =
      window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches ?? false;

    const width = Math.max(1, container.clientWidth);
    const height = Math.max(1, container.clientHeight);
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(width, height, false);
    renderer.domElement.style.width = "100%";
    renderer.domElement.style.height = "100%";
    renderer.domElement.style.display = "block";
    container.appendChild(renderer.domElement);

    const scene = new THREE.Scene();
    const fog = new THREE.FogExp2(0x191a1d, 0.042);
    scene.background = new THREE.Color(0x191a1d);
    scene.fog = fog;

    const camera = new THREE.PerspectiveCamera(44, width / height, 0.1, 100);
    camera.position.set(0, 6.4, 15.5);
    camera.lookAt(0, -0.4, -2);

    // Undulating topographic grid sharing one position buffer between lines and dots.
    const segX = 54;
    const segZ = 34;
    const planeGeo = new THREE.PlaneGeometry(48, 30, segX, segZ);
    planeGeo.rotateX(-Math.PI / 2);

    const posAttr = planeGeo.getAttribute("position") as THREE.BufferAttribute;
    const baseXZ = new Float32Array(posAttr.count * 2);
    for (let i = 0; i < posAttr.count; i++) {
      baseXZ[i * 2] = posAttr.getX(i);
      baseXZ[i * 2 + 1] = posAttr.getZ(i);
    }

    // Clean quad-grid edges (no cluttered diagonal triangulation lines).
    const cols = segX + 1;
    const rows = segZ + 1;
    const edgeIndices: number[] = [];
    for (let r = 0; r < rows; r++) {
      for (let c = 0; c < cols; c++) {
        const i = r * cols + c;
        if (c < cols - 1) edgeIndices.push(i, i + 1);
        if (r < rows - 1) edgeIndices.push(i, i + cols);
      }
    }

    const lineGeo = new THREE.BufferGeometry();
    lineGeo.setAttribute("position", posAttr);
    lineGeo.setIndex(edgeIndices);

    const lineMat = new THREE.LineBasicMaterial({
      color: 0xdfe1e5,
      transparent: true,
      opacity: 0.17,
      depthWrite: false,
    });
    const gridLines = new THREE.LineSegments(lineGeo, lineMat);
    gridLines.position.set(0, -1.6, -2.5);
    scene.add(gridLines);

    const pointMat = new THREE.PointsMaterial({
      color: 0xdfe1e5,
      size: 0.11,
      transparent: true,
      opacity: 0.35,
      sizeAttenuation: true,
      depthWrite: false,
    });
    const points = new THREE.Points(planeGeo, pointMat);
    points.position.copy(gridLines.position);
    scene.add(points);

    const pointer = { targetX: 0, targetY: 0, x: 0, y: 0 };

    function updateWaves(t: number) {
      const arr = posAttr.array as Float32Array;
      for (let i = 0; i < posAttr.count; i++) {
        const x = baseXZ[i * 2];
        const z = baseXZ[i * 2 + 1];
        const y =
          Math.sin(x * 0.21 + t * 0.36) * Math.cos(z * 0.24 - t * 0.28) * 1.45 +
          Math.sin((x * 0.14 - z * 0.18) + t * 0.24) * 0.85 +
          Math.cos(Math.hypot(x * 0.12, z * 0.14) - t * 0.32) * 0.55;
        arr[i * 3 + 1] = y;
      }
      posAttr.needsUpdate = true;
    }

    function applyTheme(next: Theme) {
      const isDark = next === "dark";
      const bgHex = isDark ? 0x191a1d : 0xf7f8fa;
      const inkHex = isDark ? 0xdfe1e5 : 0x1e1f22;
      (scene.background as THREE.Color).setHex(bgHex);
      fog.color.setHex(bgHex);
      fog.density = isDark ? 0.042 : 0.044;
      lineMat.color.setHex(inkHex);
      lineMat.opacity = isDark ? 0.17 : 0.13;
      pointMat.color.setHex(inkHex);
      pointMat.opacity = isDark ? 0.35 : 0.22;
      renderer?.render(scene, camera);
    }

    function renderFrame(t: number) {
      pointer.x += (pointer.targetX - pointer.x) * 0.045;
      pointer.y += (pointer.targetY - pointer.y) * 0.045;
      camera.position.x = pointer.x * 2.1;
      camera.position.y = 6.4 + pointer.y * 0.9;
      camera.lookAt(pointer.x * 0.6, -0.5, -2.2);
      updateWaves(t);
      renderer!.render(scene, camera);
    }

    const startTime = performance.now();
    updateWaves(0.8);
    applyTheme(themeRef.current);

    function animate(now: number) {
      if (document.hidden) {
        rafId = 0;
        return;
      }
      renderFrame((now - startTime) * 0.001 + 0.8);
      rafId = requestAnimationFrame(animate);
    }

    function startLoop() {
      if (prefersReduced || document.hidden || rafId) return;
      rafId = requestAnimationFrame(animate);
    }

    function onVisibility() {
      if (document.hidden) {
        if (rafId) {
          cancelAnimationFrame(rafId);
          rafId = 0;
        }
      } else {
        renderer?.render(scene, camera);
        startLoop();
      }
    }

    function onResize() {
      if (!container || !renderer) return;
      const w = Math.max(1, container.clientWidth);
      const h = Math.max(1, container.clientHeight);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      renderer.setSize(w, h, false);
      renderer.render(scene, camera);
    }

    function onPointerMove(e: PointerEvent) {
      const w = Math.max(window.innerWidth, 1);
      const h = Math.max(window.innerHeight, 1);
      pointer.targetX = (e.clientX / w - 0.5) * 2;
      pointer.targetY = -(e.clientY / h - 0.5) * 2;
    }

    refs.current = { applyTheme };
    startLoop();

    const ro =
      typeof ResizeObserver !== "undefined" ? new ResizeObserver(onResize) : null;
    ro?.observe(container);
    window.addEventListener("resize", onResize);
    window.addEventListener("pointermove", onPointerMove, { passive: true });
    document.addEventListener("visibilitychange", onVisibility);

    return () => {
      refs.current = null;
      if (rafId) cancelAnimationFrame(rafId);
      ro?.disconnect();
      window.removeEventListener("resize", onResize);
      window.removeEventListener("pointermove", onPointerMove);
      document.removeEventListener("visibilitychange", onVisibility);
      lineGeo.dispose();
      planeGeo.dispose();
      lineMat.dispose();
      pointMat.dispose();
      renderer?.dispose();
      renderer?.domElement.remove();
    };
  }, []);

  useEffect(() => {
    refs.current?.applyTheme(theme);
  }, [theme]);

  return (
    <div className="hero-scene" aria-hidden="true">
      <div className="hero-scene-canvas" ref={containerRef} />
      <div className="hero-scene-vignette" />
    </div>
  );
}

import { useEffect, useRef } from "react";
import { ArrowRight } from "lucide-react";
import * as THREE from "three";
import type { Theme } from "./Landing";

type SceneRefs = {
  applyTheme: (theme: Theme) => void;
};

const PARTICLE_COUNT = 1600;

function createOrbitalArc(radius: number, segments = 128, wobble = 0.08) {
  const pts = new Float32Array(segments * 3);
  for (let i = 0; i < segments; i++) {
    const a = (i / segments) * Math.PI * 2;
    const r = radius + Math.sin(a * 3) * wobble;
    pts[i * 3] = Math.cos(a) * r;
    pts[i * 3 + 1] = Math.sin(a * 2) * 0.14;
    pts[i * 3 + 2] = Math.sin(a) * r;
  }
  const geo = new THREE.BufferGeometry();
  geo.setAttribute("position", new THREE.BufferAttribute(pts, 3));
  return geo;
}

function NotFoundScene({ theme }: { theme: Theme }) {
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
    const fog = new THREE.FogExp2(0x191a1d, 0.056);
    scene.background = new THREE.Color(0x191a1d);
    scene.fog = fog;

    const camera = new THREE.PerspectiveCamera(44, width / height, 0.1, 100);
    camera.position.set(0, 2.8, 12.2);
    camera.lookAt(0, 0, 0);

    // Tilted fractured orbital disk / event-horizon ring leaving a calm center void.
    const disk = new THREE.Group();
    disk.rotation.x = 0.56;
    disk.rotation.z = -0.14;
    scene.add(disk);

    // Deterministic pseudo-random helper so initial frame is balanced & repeatable.
    let seed = 4041337;
    const rand = () => {
      seed = (seed * 1664525 + 1013904223) >>> 0;
      return seed / 4294967296;
    };

    const positions = new Float32Array(PARTICLE_COUNT * 3);
    const colors = new Float32Array(PARTICLE_COUNT * 3);
    const baseRadius = new Float32Array(PARTICLE_COUNT);
    const baseAngle = new Float32Array(PARTICLE_COUNT);
    const baseY = new Float32Array(PARTICLE_COUNT);
    const orbitSpeed = new Float32Array(PARTICLE_COUNT);
    const toneMix = new Float32Array(PARTICLE_COUNT);
    const vx = new Float32Array(PARTICLE_COUNT);
    const vy = new Float32Array(PARTICLE_COUNT);
    const vz = new Float32Array(PARTICLE_COUNT);

    for (let i = 0; i < PARTICLE_COUNT; i++) {
      // Three subtle angular fracture bands create a shattered-ring silhouette.
      let angle = rand() * Math.PI * 2;
      const frac = Math.sin(angle * 3 + 0.4);
      if (frac > 0.86) angle += 0.22;

      // Bias density toward the inner event-horizon lip while keeping center empty.
      const band = Math.pow(rand(), 1.55);
      const radius = 3.05 + band * 5.85;
      const spreadY = (rand() - 0.5) * (0.28 + band * 0.72);

      baseRadius[i] = radius;
      baseAngle[i] = angle;
      baseY[i] = spreadY;
      orbitSpeed[i] = (0.045 + rand() * 0.055) * (3.8 / radius);
      toneMix[i] = 1 - Math.min(1, band * 0.85) * (0.55 + rand() * 0.45);

      positions[i * 3] = Math.cos(angle) * radius;
      positions[i * 3 + 1] = spreadY;
      positions[i * 3 + 2] = Math.sin(angle) * radius;
    }

    const particleGeo = new THREE.BufferGeometry();
    const posAttr = new THREE.BufferAttribute(positions, 3);
    const colAttr = new THREE.BufferAttribute(colors, 3);
    particleGeo.setAttribute("position", posAttr);
    particleGeo.setAttribute("color", colAttr);

    const particleMat = new THREE.PointsMaterial({
      size: 0.075,
      vertexColors: true,
      transparent: true,
      opacity: 0.86,
      sizeAttenuation: true,
      depthWrite: false,
    });
    const particles = new THREE.Points(particleGeo, particleMat);
    disk.add(particles);

    // Subtle depth-connecting orbital arcs framing the void.
    const arcGeoInner = createOrbitalArc(3.25, 160, 0.06);
    const arcGeoOuter = createOrbitalArc(6.15, 180, 0.14);
    const arcMat = new THREE.LineBasicMaterial({
      color: 0xdfe1e5,
      transparent: true,
      opacity: 0.12,
      depthWrite: false,
    });
    const arcInner = new THREE.LineLoop(arcGeoInner, arcMat);
    const arcOuter = new THREE.LineLoop(arcGeoOuter, arcMat);
    arcOuter.rotation.z = 0.08;
    disk.add(arcInner, arcOuter);

    // Pointer raycast onto the tilted orbital disk plane for real-time 3D repulsion.
    const raycaster = new THREE.Raycaster();
    const ndc = new THREE.Vector2(99, 99);
    const diskPlane = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0);
    const worldHit = new THREE.Vector3();
    const localHit = new THREE.Vector3();
    const invMatrix = new THREE.Matrix4();
    const normalVec = new THREE.Vector3();
    let pointerActive = false;

    // Click-triggered radial shockwave state.
    const shock = {
      active: false,
      radius: 0,
      strength: 0,
      originX: 0,
      originZ: 0,
    };

    const parallax = { targetX: 0, targetY: 0, x: 0, y: 0 };

    function paintParticleColors(next: Theme) {
      const isDark = next === "dark";
      // Bright & muted exact palette pairs (pure monochrome).
      const bright = isDark
        ? [0xdf / 255, 0xe1 / 255, 0xe5 / 255]
        : [0x1e / 255, 0x1f / 255, 0x22 / 255];
      const muted = isDark
        ? [0x6e / 255, 0x72 / 255, 0x7a / 255]
        : [0x8b / 255, 0x90 / 255, 0x9d / 255];

      const arr = colAttr.array as Float32Array;
      for (let i = 0; i < PARTICLE_COUNT; i++) {
        const m = toneMix[i];
        arr[i * 3] = muted[0] + (bright[0] - muted[0]) * m;
        arr[i * 3 + 1] = muted[1] + (bright[1] - muted[1]) * m;
        arr[i * 3 + 2] = muted[2] + (bright[2] - muted[2]) * m;
      }
      colAttr.needsUpdate = true;
    }

    function applyTheme(next: Theme) {
      const isDark = next === "dark";
      const bgHex = isDark ? 0x191a1d : 0xf7f8fa;
      const inkHex = isDark ? 0xdfe1e5 : 0x1e1f22;
      (scene.background as THREE.Color).setHex(bgHex);
      fog.color.setHex(bgHex);
      fog.density = isDark ? 0.056 : 0.058;
      particleMat.opacity = isDark ? 0.88 : 0.72;
      particleMat.size = isDark ? 0.075 : 0.072;
      arcMat.color.setHex(inkHex);
      arcMat.opacity = isDark ? 0.12 : 0.1;
      paintParticleColors(next);
      renderer?.render(scene, camera);
    }

    function stepPhysics(t: number, applyForces: boolean) {
      parallax.x += (parallax.targetX - parallax.x) * 0.045;
      parallax.y += (parallax.targetY - parallax.y) * 0.045;
      disk.rotation.x = 0.56 - parallax.y * 0.16;
      disk.rotation.z = -0.14 + parallax.x * 0.12;
      disk.updateMatrixWorld();

      let hasHit = false;
      if (applyForces && pointerActive) {
        normalVec.set(0, 1, 0).applyQuaternion(disk.quaternion).normalize();
        diskPlane.setFromNormalAndCoplanarPoint(normalVec, disk.position);
        raycaster.setFromCamera(ndc, camera);
        if (raycaster.ray.intersectPlane(diskPlane, worldHit)) {
          invMatrix.copy(disk.matrixWorld).invert();
          localHit.copy(worldHit).applyMatrix4(invMatrix);
          hasHit = true;
        }
      }

      if (shock.active) {
        shock.radius += 0.28;
        shock.strength *= 0.945;
        if (shock.radius > 13 || shock.strength < 0.015) {
          shock.active = false;
        }
      }

      const pos = posAttr.array as Float32Array;
      const repulseR2 = 2.35 * 2.35;

      for (let i = 0; i < PARTICLE_COUNT; i++) {
        const i3 = i * 3;
        const a = baseAngle[i] + t * orbitSpeed[i];
        const r = baseRadius[i];
        const tx = Math.cos(a) * r;
        const ty = baseY[i] + Math.sin(t * 0.7 + baseAngle[i] * 2) * 0.12;
        const tz = Math.sin(a) * r;

        if (!applyForces) {
          pos[i3] = tx;
          pos[i3 + 1] = ty;
          pos[i3 + 2] = tz;
          continue;
        }

        let px = pos[i3];
        let py = pos[i3 + 1];
        let pz = pos[i3 + 2];

        // Elastic spring back to orbital home position.
        vx[i] += (tx - px) * 0.036;
        vy[i] += (ty - py) * 0.045;
        vz[i] += (tz - pz) * 0.036;

        // Real-time 3D cursor repulsion.
        if (hasHit) {
          const dx = px - localHit.x;
          const dz = pz - localHit.z;
          const d2 = dx * dx + dz * dz;
          if (d2 < repulseR2 && d2 > 0.0001) {
            const d = Math.sqrt(d2);
            const force = (1 - d / 2.35) * 0.22;
            vx[i] += (dx / d) * force;
            vz[i] += (dz / d) * force;
            vy[i] += (py - localHit.y) * force * 0.2;
          }
        }

        // Click-triggered radial shockwave pulse.
        if (shock.active) {
          const sx = px - shock.originX;
          const sz = pz - shock.originZ;
          const sd = Math.hypot(sx, sz) || 0.001;
          const bandDist = Math.abs(sd - shock.radius);
          if (bandDist < 1.1) {
            const impulse = (1 - bandDist / 1.1) * shock.strength * 0.38;
            vx[i] += (sx / sd) * impulse;
            vz[i] += (sz / sd) * impulse;
            vy[i] += (i % 2 === 0 ? 1 : -1) * impulse * 0.25;
          }
        }

        // Velocity damping & integration.
        vx[i] *= 0.88;
        vy[i] *= 0.88;
        vz[i] *= 0.88;
        pos[i3] = px + vx[i];
        pos[i3 + 1] = py + vy[i];
        pos[i3 + 2] = pz + vz[i];
      }

      posAttr.needsUpdate = true;
      arcInner.rotation.y = t * 0.05;
      arcOuter.rotation.y = -t * 0.035;
      renderer!.render(scene, camera);
    }

    const startTime = performance.now();
    stepPhysics(1.4, false);
    applyTheme(themeRef.current);

    function animate(now: number) {
      if (document.hidden) {
        rafId = 0;
        return;
      }
      stepPhysics((now - startTime) * 0.001 + 1.4, true);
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

    const host = container.closest(".notfound-screen") ?? window;

    function onPointerMove(e: Event) {
      const pe = e as PointerEvent;
      if (!container) return;
      const rect = container.getBoundingClientRect();
      ndc.x = ((pe.clientX - rect.left) / Math.max(rect.width, 1)) * 2 - 1;
      ndc.y = -((pe.clientY - rect.top) / Math.max(rect.height, 1)) * 2 + 1;
      parallax.targetX = ndc.x;
      parallax.targetY = ndc.y;
      pointerActive =
        pe.clientX >= rect.left &&
        pe.clientX <= rect.right &&
        pe.clientY >= rect.top &&
        pe.clientY <= rect.bottom;
    }

    function onPointerLeave() {
      pointerActive = false;
    }

    function onPointerDown(e: Event) {
      if (prefersReduced) return;
      const pe = e as PointerEvent;
      const target = pe.target as HTMLElement | null;
      if (target?.closest("a, button")) return;
      if (!container) return;
      const rect = container.getBoundingClientRect();
      const clickNdc = new THREE.Vector2(
        ((pe.clientX - rect.left) / Math.max(rect.width, 1)) * 2 - 1,
        -((pe.clientY - rect.top) / Math.max(rect.height, 1)) * 2 + 1,
      );
      normalVec.set(0, 1, 0).applyQuaternion(disk.quaternion).normalize();
      diskPlane.setFromNormalAndCoplanarPoint(normalVec, disk.position);
      raycaster.setFromCamera(clickNdc, camera);
      if (raycaster.ray.intersectPlane(diskPlane, worldHit)) {
        invMatrix.copy(disk.matrixWorld).invert();
        localHit.copy(worldHit).applyMatrix4(invMatrix);
        shock.originX = localHit.x;
        shock.originZ = localHit.z;
      } else {
        shock.originX = 0;
        shock.originZ = 0;
      }
      shock.radius = 0.2;
      shock.strength = 1.0;
      shock.active = true;
    }

    refs.current = { applyTheme };
    startLoop();

    const ro =
      typeof ResizeObserver !== "undefined" ? new ResizeObserver(onResize) : null;
    ro?.observe(container);
    window.addEventListener("resize", onResize);
    host.addEventListener("pointermove", onPointerMove, { passive: true });
    host.addEventListener("pointerleave", onPointerLeave);
    host.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("visibilitychange", onVisibility);

    return () => {
      refs.current = null;
      if (rafId) cancelAnimationFrame(rafId);
      ro?.disconnect();
      window.removeEventListener("resize", onResize);
      host.removeEventListener("pointermove", onPointerMove);
      host.removeEventListener("pointerleave", onPointerLeave);
      host.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("visibilitychange", onVisibility);
      particleGeo.dispose();
      particleMat.dispose();
      arcGeoInner.dispose();
      arcGeoOuter.dispose();
      arcMat.dispose();
      renderer?.dispose();
      renderer?.domElement.remove();
    };
  }, []);

  useEffect(() => {
    refs.current?.applyTheme(theme);
  }, [theme]);

  return (
    <div className="notfound-backdrop" aria-hidden="true">
      <div className="nf-scene-canvas" ref={containerRef} />
      <div className="notfound-vignette" />
    </div>
  );
}

export function NotFound({ route, theme }: { route: string; theme: Theme }) {
  const safeRoute =
    route.length > 36 ? route.slice(0, 36) + "…" : route || "unknown";

  return (
    <main className="notfound-screen">
      <NotFoundScene theme={theme} />

      {/* Architectural Corner Telemetry (desktop) */}
      <span className="nf-corner nf-tl" aria-hidden="true">
        HTTP 404
      </span>
      <span className="nf-corner nf-tr" aria-hidden="true">
        UNMAPPED ROUTE
      </span>
      <span className="nf-corner nf-bl" aria-hidden="true">
        -#{safeRoute}
      </span>
      <span className="nf-corner nf-br" aria-hidden="true">
        PROFF // WORKSPACE
      </span>

      {/* Gallery-Grade Layered Typography Centerpiece */}
      <div className="notfound-stage">
        <div className="nf-lockup">
          <div className="nf-ghost-404" aria-hidden="true">
            4<em className="nf-ghost-zero">0</em>4
          </div>
          <h1 className="nf-title">
            Page <em className="serif-accent">not found</em>
          </h1>
        </div>

        <div
          className="nf-trace"
          role="status"
          aria-label="Requested route not found"
        >
          <span className="nf-trace-rem">- #{safeRoute}</span>
          <span className="nf-trace-arrow" aria-hidden="true">
            →
          </span>
          <span className="nf-trace-add">+ #dashboard</span>
        </div>

        <div className="nf-actions">
          <a className="primary" href="#dashboard">
            Go to dashboard <ArrowRight />
          </a>
          <a className="secondary" href="#new">
            New review
          </a>
        </div>
      </div>
    </main>
  );
}

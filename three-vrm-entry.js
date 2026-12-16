import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { VRMLoaderPlugin, VRMUtils } from '@pixiv/three-vrm';

export async function initChar3D(canvas, opts) {
  opts = opts || {};
  const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: !opts.lite, powerPreference: 'low-power' });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, opts.lite ? 1.25 : 2));
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(30, 1, 0.1, 20);
  camera.position.set(0, 1.32, 2.75);
  scene.add(new THREE.AmbientLight(0xffffff, 1.15));
  const key = new THREE.DirectionalLight(0xffffff, 1.6); key.position.set(1.2, 2.2, 2.5); scene.add(key);
  const rim = new THREE.PointLight(0xc084fc, 12, 8); rim.position.set(-1.6, 1.6, -1.2); scene.add(rim);
  const disc = new THREE.Mesh(new THREE.CircleGeometry(0.62, 40),
    new THREE.MeshBasicMaterial({ color: 0xc084fc, transparent: true, opacity: 0.28 }));
  disc.rotation.x = -Math.PI / 2; disc.position.y = 0.01; scene.add(disc);
  const ring = new THREE.Mesh(new THREE.RingGeometry(0.58, 0.63, 48),
    new THREE.MeshBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0.75, side: THREE.DoubleSide }));
  ring.rotation.x = -Math.PI / 2; ring.position.y = 0.015; scene.add(ring);

  const loader = new GLTFLoader();
  loader.register((parser) => new VRMLoaderPlugin(parser));
  const gltf = await loader.loadAsync(opts.url || 'character.vrm');
  const vrm = gltf.userData.vrm;
  VRMUtils.removeUnnecessaryVertices(gltf.scene);
  VRMUtils.rotateVRM0(vrm);
  scene.add(vrm.scene);

  const B = (n) => vrm.humanoid && vrm.humanoid.getNormalizedBoneNode(n);
  const bones = {};
  ['hips','spine','chest','neck','head','leftUpperArm','leftLowerArm','leftHand',
   'rightUpperArm','rightLowerArm','rightHand','leftUpperLeg','leftLowerLeg','leftFoot',
   'rightUpperLeg','rightLowerLeg','rightFoot'].forEach((n) => { bones[n] = B(n); });
  const hipsBaseY = bones.hips ? bones.hips.position.y : 0;

  let pose = 'stand', poseT = 1, fromPose = null, toPose = null;
  let speaking = false, smileT = 0, gestureT = -1, running = true, raf = 0;
  let blinkNext = 1.5 + Math.random() * 2.5, blinkT = -1;
  const clock = new THREE.Clock();
  let elapsed = 0;

  function poseTargets(p) {
    const z = { x: 0, y: 0, z: 0 };
    const t = { hipsY: hipsBaseY, camY: 1.32, lookY: 1.12 };
    ['spine','chest','neck','head','leftUpperArm','leftLowerArm','rightUpperArm','rightLowerArm',
     'leftUpperLeg','leftLowerLeg','leftFoot','rightUpperLeg','rightLowerLeg','rightFoot']
      .forEach((n) => { t[n] = { ...z }; });
    if (p === 'sit') {
      t.hipsY = hipsBaseY - 0.42; t.camY = 1.02; t.lookY = 0.88;
      t.leftUpperLeg.x = -1.45; t.rightUpperLeg.x = -1.45;
      t.leftUpperLeg.z = 0.08; t.rightUpperLeg.z = -0.08;
      t.leftLowerLeg.x = 1.42; t.rightLowerLeg.x = 1.42;
      t.leftFoot.x = -0.08; t.rightFoot.x = -0.08;
      t.spine.x = 0.06;
      t.leftUpperArm.z = -0.92; t.rightUpperArm.z = 0.92;
      t.leftUpperArm.x = -0.42; t.rightUpperArm.x = -0.42;
      t.leftLowerArm.x = -0.55; t.rightLowerArm.x = -0.55;
    } else {
      t.leftUpperArm.z = -1.22; t.rightUpperArm.z = 1.22;
      t.leftUpperArm.x = -0.06; t.rightUpperArm.x = -0.06;
      t.leftLowerArm.x = -0.18; t.rightLowerArm.x = -0.18;
      t.leftUpperLeg.z = 0.03; t.rightUpperLeg.z = -0.03;
    }
    return t;
  }
  let cur = poseTargets('stand');
  function clonePose(p) { const c = { hipsY: p.hipsY, camY: p.camY, lookY: p.lookY };
    Object.keys(p).forEach((k) => { if (typeof p[k] === 'object') c[k] = { ...p[k] }; }); return c; }

  function resize() {
    const w = canvas.clientWidth || 320, h = canvas.clientHeight || 400;
    renderer.setSize(w, h, false);
    camera.aspect = w / h; camera.updateProjectionMatrix();
  }
  const ro = window.ResizeObserver ? new ResizeObserver(resize) : null;
  if (ro) ro.observe(canvas);
  resize();

  function setExpr(name, v) {
    try { if (vrm.expressionManager) vrm.expressionManager.setValue(name, v); } catch (e) {}
  }
  const visemes = ['aa', 'ih', 'ou', 'ee', 'oh'];

  function frame() {
    raf = requestAnimationFrame(frame);
    if (!running || document.hidden) { clock.getDelta(); return; }
    const dt = Math.min(clock.getDelta(), 0.05);
    elapsed += dt;
    const t = elapsed;
    if (poseT < 1 && fromPose && toPose) {
      poseT = Math.min(1, poseT + dt / 0.9);
      const e = poseT * poseT * (3 - 2 * poseT);
      cur = clonePose(toPose);
      cur.hipsY = fromPose.hipsY + (toPose.hipsY - fromPose.hipsY) * e;
      cur.camY = fromPose.camY + (toPose.camY - fromPose.camY) * e;
      cur.lookY = fromPose.lookY + (toPose.lookY - fromPose.lookY) * e;
      Object.keys(toPose).forEach((k) => {
        if (typeof toPose[k] === 'object') ['x','y','z'].forEach((a) => {
          cur[k][a] = fromPose[k][a] + (toPose[k][a] - fromPose[k][a]) * e;
        });
      });
    }
    // apply pose + idle life
    Object.keys(cur).forEach((k) => {
      if (typeof cur[k] === 'object' && bones[k]) bones[k].rotation.set(cur[k].x, cur[k].y, cur[k].z);
    });
    if (bones.hips) bones.hips.position.y = cur.hipsY + (pose === 'stand' ? Math.sin(t * 1.6) * 0.006 : 0);
    if (bones.chest) bones.chest.rotation.x += Math.sin(t * 1.6) * 0.022;           // breathing
    if (bones.spine) bones.spine.rotation.y += Math.sin(t * 0.45) * 0.03;            // sway
    if (bones.head) {
      bones.head.rotation.y += Math.sin(t * 0.6) * 0.09;
      bones.head.rotation.x += Math.sin(t * 0.83) * 0.035;
      bones.head.rotation.z += Math.sin(t * 0.5) * 0.03;
    }
    if (bones.leftUpperArm) bones.leftUpperArm.rotation.x += Math.sin(t * 1.6) * 0.02;
    if (bones.rightUpperArm) bones.rightUpperArm.rotation.x += Math.sin(t * 1.6 + 0.4) * 0.02;
    // salam + wave gesture (2.6s)
    if (gestureT >= 0) {
      gestureT += dt;
      const g = gestureT;
      if (g < 1.1) { // salam: hand to chest, gentle bow
        const e = Math.sin(Math.min(g / 1.1, 1) * Math.PI);
        if (bones.rightUpperArm) { bones.rightUpperArm.rotation.x -= 0.75 * e; bones.rightUpperArm.rotation.z -= 0.55 * e; }
        if (bones.rightLowerArm) bones.rightLowerArm.rotation.x -= 1.85 * e;
        if (bones.head) bones.head.rotation.x += 0.28 * e;
        if (bones.spine) bones.spine.rotation.x += 0.12 * e;
      } else if (g < 2.6) { // wave
        const e = Math.sin(Math.min((g - 1.1) / 1.5, 1) * Math.PI);
        if (bones.rightUpperArm) bones.rightUpperArm.rotation.z += 1.55 * e;
        if (bones.rightLowerArm) bones.rightLowerArm.rotation.z += Math.sin((g - 1.1) * 11) * 0.55 * e;
      } else gestureT = -1;
    }
    // blink
    blinkNext -= dt;
    if (blinkNext <= 0 && blinkT < 0) { blinkT = 0; blinkNext = 1.8 + Math.random() * 3.2; }
    if (blinkT >= 0) {
      blinkT += dt;
      const v = Math.sin(Math.min(blinkT / 0.24, 1) * Math.PI);
      setExpr('blink', v);
      if (blinkT >= 0.24) { blinkT = -1; setExpr('blink', 0); }
    }
    // smile / happy
    if (smileT > 0) { smileT -= dt; setExpr('happy', Math.min(0.75, smileT)); }
    else setExpr('happy', speaking ? 0.25 : 0.12);
    // lip-sync approx while speaking
    if (speaking) {
      const idx = Math.floor(t * 9) % visemes.length;
      visemes.forEach((v, i) => setExpr(v, i === idx ? 0.35 + Math.abs(Math.sin(t * 13)) * 0.55 : 0));
      if (bones.head) bones.head.rotation.x += Math.sin(t * 7) * 0.015;
    } else visemes.forEach((v) => setExpr(v, 0));
    camera.position.y += (cur.camY - camera.position.y) * Math.min(1, dt * 3);
    camera.lookAt(0, cur.lookY, 0);
    ring.rotation.z += dt * 0.25;
    try { vrm.update(dt); } catch (e) {}   // spring bones (hair) + expressions
    renderer.render(scene, camera);
  }
  frame();

  return {
    setPose(p) {
      if (p === pose && poseT >= 1) return;
      pose = p; fromPose = clonePose(cur); toPose = poseTargets(p); poseT = 0;
    },
    getPose() { return pose; },
    wave() { if (gestureT < 0) gestureT = 0; smileT = 2.6; },
    smile() { smileT = 2.2; },
    setSpeaking(v) { speaking = !!v; if (v) smileT = Math.max(smileT, 0.6); },
    setRunning(v) { running = !!v; },
    setLite(v) { renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, v ? 1.25 : 2)); resize(); },
    dispose() { cancelAnimationFrame(raf); if (ro) ro.disconnect(); renderer.dispose(); }
  };
}

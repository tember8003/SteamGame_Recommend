"use client";
import { useEffect, useRef, useState } from 'react';
import styles from './StorefrontBackground.module.css';

export default function StorefrontBackground() {
  const video = useRef<HTMLVideoElement>(null);
  const [enabled, setEnabled] = useState(false);
  useEffect(() => {
    const query = window.matchMedia('(prefers-reduced-motion: reduce), (max-width: 900px), (pointer: coarse), (hover: none)');
    const connection = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection;
    const update = () => setEnabled(!query.matches && !connection?.saveData);
    update();
    query.addEventListener('change', update);
    return () => query.removeEventListener('change', update);
  }, []);
  useEffect(() => {
    if (!enabled) return;
    const update = () => {
      if (document.hidden) video.current?.pause();
      else void video.current?.play().catch(() => {});
    };
    update();
    document.addEventListener('visibilitychange', update);
    return () => document.removeEventListener('visibilitychange', update);
  }, [enabled]);
  return (
    <div className={styles.backdrop} aria-hidden="true">
      {enabled && <video ref={video} autoPlay muted loop playsInline preload="none" poster="/images/storefront/sunset.jpg"><source src="/images/storefront/sunset.mp4" type="video/mp4" /></video>}
    </div>
  );
}

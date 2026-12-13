import type { ElementType, HTMLAttributes, ReactNode } from "react";
import styles from "./GlassPanel.module.css";

// 기존 호출부를 유지하면서 같은 카드 표면과 테두리를 제공한다
export default function GlassPanel({
  as: Tag = "div",
  children,
  className,
  ...rest
}: {
  as?: ElementType;
  children: ReactNode;
  className?: string;
} & HTMLAttributes<HTMLElement>) {
  const cls = [styles.panel, className].filter(Boolean).join(" ");
  return (
    <Tag className={cls} {...rest}>
      {children}
    </Tag>
  );
}

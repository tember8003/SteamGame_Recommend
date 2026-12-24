import type { ElementType, HTMLAttributes, ReactNode, Ref } from "react";
import styles from "./GlassPanel.module.css";

// 기존 호출부를 유지하면서 같은 카드 표면과 테두리를 제공한다
export default function GlassPanel({
  as: Tag = "div",
  children,
  className,
  ref,
  ...rest
}: {
  as?: ElementType;
  children: ReactNode;
  className?: string;
  ref?: Ref<HTMLElement>;
} & HTMLAttributes<HTMLElement>) {
  const cls = [styles.panel, className].filter(Boolean).join(" ");
  return (
    <Tag ref={ref} className={cls} {...rest}>
      {children}
    </Tag>
  );
}

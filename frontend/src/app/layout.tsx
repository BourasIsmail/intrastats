import type { Metadata } from "next";
import type { ReactNode } from "react";
import { AuthProvider } from "@/lib/auth";
import { I18nProvider } from "@/lib/i18n";
import { traduire, type Lang } from "@/lib/i18n/core";
import "./globals.css";

// L'application est en français seulement : plus de choix de langue (le dictionnaire arabe reste dans le code, inutilisé).
async function langue(): Promise<Lang> {
  return "fr";
}

export async function generateMetadata(): Promise<Metadata> {
  const lang = await langue();
  return { title: traduire(lang, "app.titre"), description: traduire(lang, "app.description") };
}

export default async function RootLayout({ children }: { children: ReactNode }) {
  const lang = await langue();
  return (
    <html lang={lang} dir={lang === "ar" ? "rtl" : "ltr"}>
      <body>
        <I18nProvider initiale={lang}>
          <AuthProvider>{children}</AuthProvider>
        </I18nProvider>
      </body>
    </html>
  );
}

import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { ApiError, apiBaseUrl, requestApi } from '@/shared/api/client';
import { BrandMark, Button, InfoBox, Text, Toast, colors } from '@/shared/ui';

type Result = { status: 'success' } | { status: 'error'; message: string };

export default function ConnectionTestRoute() {
  const [testing, setTesting] = useState(false);
  const [result, setResult] = useState<Result | null>(null);

  async function testConnection() {
    setTesting(true);
    setResult(null);
    try {
      const health = await requestApi<{ status?: unknown }>('/health');
      setResult(health.status === 'UP'
        ? { status: 'success' }
        : { status: 'error', message: 'O endereço respondeu, mas o retorno de /health foi inesperado.' });
    } catch (error) {
      const message = error instanceof ApiError && error.status > 0
        ? `A API respondeu com HTTP ${error.status}. Confira a porta e os logs do Compose.`
        : 'Confira se o Compose está rodando e se o emulador consegue acessar o endereço abaixo.';
      setResult({ status: 'error', message });
    } finally {
      setTesting(false);
    }
  }

  return (
    <SafeAreaView style={styles.safeArea}>
      <ScrollView contentContainerStyle={styles.content}>
        <BrandMark />

        <View style={styles.title}>
          <Text variant="title28" accessibilityRole="header">Teste de conexão</Text>
          <Text variant="body15" color="textMuted">Confira se o emulador consegue acessar a API antes de entrar.</Text>
        </View>

        <InfoBox icon="activity">
          <Text variant="body14Medium">Endereço consultado</Text>
          <Text variant="body14" selectable>{apiBaseUrl ? `${apiBaseUrl}/health` : 'Preencha EXPO_PUBLIC_API_URL em app/.env.'}</Text>
        </InfoBox>

        <Button label="Testar conexão" onPress={testConnection} isLoading={testing} disabled={!apiBaseUrl} />

        {result?.status === 'success' && (
          <View accessibilityLiveRegion="polite">
            <InfoBox icon="check" tone="success">
              <Text variant="body14Medium">API conectada</Text>
              <Text variant="body14">O emulador recebeu o status UP.</Text>
            </InfoBox>
          </View>
        )}
        {result?.status === 'error' && <Toast type="error" title="Falha de conexão" message={result.message} />}

        <Button label="Voltar para entrar" variant="text" onPress={() => router.replace('/entrar')} />
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safeArea: { flex: 1, backgroundColor: colors.surfaceWhite },
  content: { flexGrow: 1, padding: 24, gap: 20 },
  title: { marginTop: 28, gap: 8 },
});

import { Stack } from 'expo-router';

export default function AuthLayout() {
  return (
    <Stack screenOptions={{ headerShown: false }}>
      <Stack.Protected guard={__DEV__}>
        <Stack.Screen name="teste-conexao" />
      </Stack.Protected>
    </Stack>
  );
}

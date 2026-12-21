import { useMutation } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import { login } from '../api/client'
import { useTitle } from '../title'

const DEMO = { email: import.meta.env.VITE_DEMO_EMAIL ?? '', password: import.meta.env.VITE_DEMO_PASSWORD ?? '' }
const SOURCE = 'https://github.com/joaopferreira7/document-flow'

export function Login() {
  const recorded = import.meta.env.VITE_RECORDED === 'true'
  useTitle('Entrar')
  const enter = useMutation({
    mutationFn: ({ email, password }: { email: string; password: string }) => login(email, password),
  })

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    enter.mutate({ email: String(data.get('email')), password: String(data.get('password')) })
  }

  return (
    <main className="login">
      <div className="login-side">
        <span className="logo">DocumentFlow</span>
        <div className="login-box">
          <h1>Conferência de notas, pedidos e pagamentos</h1>
          {(recorded || (DEMO.email && DEMO.password)) && (
            <div className="demo">
              <button type="button" className="primary" disabled={enter.isPending} onClick={() => enter.mutate(DEMO)}>
                Abrir a demonstração
              </button>
              <p className="small">Somente leitura, com dados inventados.</p>
              {recorded && <p className="small">Esta página não tem servidor: ela mostra respostas gravadas da API. O <a href={SOURCE}>código da API</a> está no GitHub.</p>}
            </div>
          )}
          {recorded && enter.error && <p className="error" role="alert">{enter.error.message}</p>}
          {!recorded && (
            <form aria-label="Entrar com a sua conta" onSubmit={submit}>
              <label>E-mail<input name="email" type="email" autoComplete="username" required /></label>
              <label>Senha<input name="password" type="password" autoComplete="current-password" required /></label>
              {enter.error && <p className="error" role="alert">{enter.error.message}</p>}
              <button type="submit" disabled={enter.isPending}>{enter.isPending ? 'Entrando…' : 'Entrar'}</button>
            </form>
          )}
        </div>
        <span className="small">Projeto de portfólio</span>
      </div>
      <div className="login-example">
        <table aria-label="Exemplo de conferência">
          <thead><tr><th scope="col">Parafuso M8</th><th scope="col">Pedido</th><th scope="col">Nota 1042</th></tr></thead>
          <tbody>
            <tr><th scope="row">Quantidade</th><td>1.000</td><td>1.000</td></tr>
            <tr><th scope="row">Preço</th><td>R$ 0,30</td><td className="wrong">R$ 0,35</td></tr>
            <tr><th scope="row">Total</th><td>R$ 300,00</td><td className="wrong">R$ 350,00</td></tr>
          </tbody>
          <tfoot><tr><td colSpan={3}>A nota cobra R$ 50,00 a mais que o pedido.</td></tr></tfoot>
        </table>
      </div>
    </main>
  )
}

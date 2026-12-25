import { useMutation } from '@tanstack/react-query'
import type { FormEvent } from 'react'
import { ApiError, login } from '../api/client'
import { useTitle } from '../title'

const DEMO = { email: import.meta.env.VITE_DEMO_EMAIL ?? '', password: import.meta.env.VITE_DEMO_PASSWORD ?? '' }

export function Login() {
  const demo = Boolean(DEMO.email && DEMO.password)
  useTitle('Entrar')
  const enter = useMutation({
    mutationFn: ({ email, password }: { email: string; password: string }) => login(email, password),
  })

  // só a recusa do que foi digitado fala dos campos: sem conexão, eles podem estar certos
  const typed = enter.variables !== DEMO
  const refused = typed && enter.error instanceof ApiError && enter.error.status === 401
  const field = { required: true, 'aria-invalid': refused, 'aria-describedby': typed && enter.error ? 'login-error' : undefined }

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
          {demo && (
            <div className="demo">
              <button type="button" className="primary" disabled={enter.isPending} onClick={() => enter.mutate(DEMO)}>
                Abrir a demonstração
              </button>
              <p className="small">Somente leitura, com dados inventados.</p>
            </div>
          )}
          <form aria-label="Entrar com a sua conta" onSubmit={submit}>
            <label>E-mail<input name="email" type="email" autoComplete="username" {...field} /></label>
            <label>Senha<input name="password" type="password" autoComplete="current-password" {...field} /></label>
            {enter.error && <p id="login-error" className="error" role="alert">{enter.error.message}</p>}
            <button type="submit" className={demo ? undefined : 'primary'} disabled={enter.isPending}>{enter.isPending ? 'Entrando…' : 'Entrar'}</button>
          </form>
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

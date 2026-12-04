import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { AuthProvider } from './auth/AuthProvider'
import { AvisoSesion } from './componentes/AvisoSesion'
import { AvisosDeMensajes } from './componentes/AvisosDeMensajes'
import { RutaProtegida } from './auth/RutaProtegida'
import { Inicio } from './pages/Inicio'
import { NoEncontrado } from './pages/NoEncontrado'
import { LayoutBackoffice } from './pages/backoffice/LayoutBackoffice'
import { Login } from './pages/backoffice/Login'
import { CambiarPassword } from './pages/backoffice/CambiarPassword'
import { PanelBackoffice } from './pages/backoffice/PanelBackoffice'
import { ReporteActividad } from './pages/backoffice/ReporteActividad'
import { Usuarios } from './pages/backoffice/Usuarios'
import { Funcionarios } from './pages/backoffice/Funcionarios'
import { Nodos } from './pages/backoffice/Nodos'
import { Auditoria } from './pages/backoffice/Auditoria'
import { Ingresar } from './pages/frontoffice/Ingresar'
import { IngresoCallback } from './pages/frontoffice/IngresoCallback'
import { MiCuenta } from './pages/frontoffice/MiCuenta'
import { NuevaGuia } from './pages/frontoffice/NuevaGuia'
import { MisGuias } from './pages/frontoffice/MisGuias'
import { Empresa } from './pages/frontoffice/Empresa'
import { PerfilEmpresa } from './pages/frontoffice/PerfilEmpresa'
import { VehiculosEmpresa } from './pages/frontoffice/VehiculosEmpresa'
import { GuiasEmpresa } from './pages/frontoffice/GuiasEmpresa'
import { SolicitudesEmpresa } from './pages/backoffice/SolicitudesEmpresa'
import { LayoutFuncionario } from './pages/funcionario/LayoutFuncionario'
import { EmpresasFuncionario } from './pages/funcionario/Empresas'
import { DetalleEmpresaFuncionario } from './pages/funcionario/DetalleEmpresa'
import { VehiculosFuncionario } from './pages/funcionario/Vehiculos'
import { ViajesFuncionario } from './pages/funcionario/Viajes'
import { DetalleViajeFuncionario } from './pages/funcionario/DetalleViaje'
import { ValidarPermiso } from './pages/publico/ValidarPermiso'
import { CasosFuncionario } from './pages/funcionario/Casos'
import { DetalleCasoFuncionario } from './pages/funcionario/DetalleCaso'
import { Infracciones } from './pages/frontoffice/Infracciones'
import { ReglasFiscalizacion } from './pages/backoffice/ReglasFiscalizacion'
import { EstadisticasPublicas } from './pages/publico/EstadisticasPublicas'
import { ROLES } from './tipos'

export default function App() {
  return (
    <AuthProvider>
      <AvisoSesion />
      <AvisosDeMensajes />
      <BrowserRouter>
        <Routes>
          <Route path="/" element={<Inicio />} />
          <Route path="/validar-permiso" element={<ValidarPermiso />} />
          <Route path="/estadisticas" element={<EstadisticasPublicas />} />
          <Route path="/ingresar" element={<Ingresar />} />
          <Route path="/ingreso" element={<IngresoCallback />} />
          <Route
            path="/mi-cuenta"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO, ROLES.CHOFER, ROLES.FUNCIONARIO]} login="/ingresar">
                <MiCuenta />
              </RutaProtegida>
            }
          />
          <Route
            path="/guias/nueva"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO]} login="/ingresar">
                <NuevaGuia />
              </RutaProtegida>
            }
          />
          <Route
            path="/mis-guias"
            element={
              <RutaProtegida roles={[ROLES.CHOFER]} login="/ingresar">
                <MisGuias />
              </RutaProtegida>
            }
          />
          <Route
            path="/mi-empresa"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO, ROLES.CHOFER]} login="/ingresar">
                <Empresa />
              </RutaProtegida>
            }
          />
          <Route
            path="/mi-empresa/perfil"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO, ROLES.CHOFER]} login="/ingresar">
                <PerfilEmpresa />
              </RutaProtegida>
            }
          />
          <Route
            path="/mi-empresa/vehiculos"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO, ROLES.CHOFER]} login="/ingresar">
                <VehiculosEmpresa />
              </RutaProtegida>
            }
          />
          <Route
            path="/mi-empresa/guias"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO, ROLES.CHOFER]} login="/ingresar">
                <GuiasEmpresa />
              </RutaProtegida>
            }
          />
          <Route
            path="/mi-empresa/infracciones"
            element={
              <RutaProtegida roles={[ROLES.CIUDADANO, ROLES.CHOFER]} login="/ingresar">
                <Infracciones />
              </RutaProtegida>
            }
          />
          <Route path="/funcionario" element={
            <RutaProtegida roles={[ROLES.FUNCIONARIO]} login="/ingresar">
              <LayoutFuncionario />
            </RutaProtegida>
          }>
            <Route index element={<Navigate to="/funcionario/empresas" replace />} />
            <Route path="empresas" element={<EmpresasFuncionario />} />
            <Route path="empresas/:id" element={<DetalleEmpresaFuncionario />} />
            <Route path="empresas/:id/vehiculos" element={<VehiculosFuncionario />} />
            <Route path="empresas/:id/viajes" element={<ViajesFuncionario />} />
            <Route path="empresas/:id/viajes/:guiaId" element={<DetalleViajeFuncionario />} />
            <Route path="solicitudes-responsables" element={<SolicitudesEmpresa backoffice={false} />} />
            <Route path="casos" element={<CasosFuncionario />} />
            <Route path="casos/:id" element={<DetalleCasoFuncionario />} />
          </Route>
          <Route path="/backoffice/login" element={<Login />} />
          <Route
            path="/backoffice/cambiar-password"
            element={
              <RutaProtegida roles={[ROLES.ADMINISTRADOR, ROLES.AUTORIDAD, ROLES.FUNCIONARIO]}>
                <CambiarPassword />
              </RutaProtegida>
            }
          />
          <Route
            path="/backoffice"
            element={
              <RutaProtegida roles={[ROLES.ADMINISTRADOR, ROLES.AUTORIDAD, ROLES.FUNCIONARIO]}>
                <LayoutBackoffice />
              </RutaProtegida>
            }
          >
            <Route index element={<PanelBackoffice />} />
            <Route path="reportes" element={<RutaProtegida roles={[ROLES.AUTORIDAD]}><ReporteActividad /></RutaProtegida>} />
            <Route
              path="usuarios"
              element={
                <RutaProtegida roles={[ROLES.ADMINISTRADOR]}>
                  <Usuarios />
                </RutaProtegida>
              }
            />
            <Route path="auditoria" element={<Auditoria />} />
            <Route
              path="solicitudes-empresa"
              element={
                <RutaProtegida roles={[ROLES.ADMINISTRADOR, ROLES.FUNCIONARIO]}>
                  <SolicitudesEmpresa />
                </RutaProtegida>
              }
            />
            <Route
              path="funcionarios"
              element={
                <RutaProtegida roles={[ROLES.ADMINISTRADOR]}>
                  <Funcionarios />
                </RutaProtegida>
              }
            />
            <Route
              path="reglas"
              element={
                <RutaProtegida roles={[ROLES.ADMINISTRADOR]}>
                  <ReglasFiscalizacion />
                </RutaProtegida>
              }
            />
            <Route
              path="nodos"
              element={
                <RutaProtegida roles={[ROLES.ADMINISTRADOR]}>
                  <Nodos />
                </RutaProtegida>
              }
            />
          </Route>
          <Route path="*" element={<NoEncontrado />} />
        </Routes>
      </BrowserRouter>
    </AuthProvider>
  )
}

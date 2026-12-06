package br.com.nexus.performance;
interface IShellService {
    String execute(String script) = 1;
    void destroy() = 16777114;
}

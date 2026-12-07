from langchain_community.agent_toolkits.load_tools import load_tools
from langchain_community.tools import ShellTool
from langchain_experimental.agents import create_pandas_dataframe_agent


def agent(llm, df):
    # ruleid: llm06-agent-with-dangerous-tools
    tools = [ShellTool()]
    # ruleid: llm06-agent-with-dangerous-tools
    more = load_tools(["terminal", "llm-math"], llm=llm)
    # ok: llm06-agent-with-dangerous-tools
    math = load_tools(["llm-math"], llm=llm)
    # ruleid: llm06-agent-with-dangerous-tools
    pandas = create_pandas_dataframe_agent(llm, df, allow_dangerous_code=True)
    return tools, more, math, pandas
